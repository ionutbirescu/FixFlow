package com.fixflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.ai.AiReportException;
import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.model.Severity;
import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Profile("gemini")
public class GeminiAiReportService implements AiReportService {

    private static final PromptTemplate REPORT_PROMPT_TEMPLATE =
            new PromptTemplate(new ClassPathResource("prompts/report.st"));
    private static final BeanOutputConverter<GeneratedReport> OUTPUT_CONVERTER =
            new BeanOutputConverter<>(GeneratedReport.class);
    private static final ObjectMapper SCHEDULE_JSON_READER = new ObjectMapper();
    private static final int GEMINI_TIMEOUT_MILLIS = 30_000;
    private static final int MAX_GENERATE_ATTEMPTS = 2;

    private final ChatClient chatClient;
    private final MaintenanceScheduleLookup scheduleLookup;
    private final Path imagesDir;

    public GeminiAiReportService(
            @Value("${GEMINI_API_KEY:}") String apiKey,
            @Value("${fixflow.gemini.model:gemini-2.0-flash}") String model,
            @Value("${fixflow.mcp.url:http://localhost:8090}") String mcpServerUrl,
            @Value("${fixflow.images.dir:/data/images}") String imagesDir) {
        this(buildWiring(apiKey, model, mcpServerUrl), imagesDir);
    }

    private GeminiAiReportService(Wiring wiring, String imagesDir) {
        this(wiring.chatClient(), wiring.scheduleLookup(), imagesDir);
    }

    GeminiAiReportService(ChatClient chatClient, String imagesDir) {
        this(chatClient, machineId -> Optional.empty(), imagesDir);
    }

    GeminiAiReportService(ChatClient chatClient, MaintenanceScheduleLookup scheduleLookup, String imagesDir) {
        this.chatClient = chatClient;
        this.scheduleLookup = scheduleLookup;
        this.imagesDir = Path.of(imagesDir);
    }

    private static Wiring buildWiring(String apiKey, String model, String mcpServerUrl) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY must be set when the gemini profile is active");
        }
        McpSyncClient mcpSyncClient = connectToMcpServer(mcpServerUrl);

        Client genAiClient = Client.builder()
                .apiKey(apiKey)
                .httpOptions(HttpOptions.builder().timeout(GEMINI_TIMEOUT_MILLIS).build())
                .build();
        GoogleGenAiChatModel chatModel = GoogleGenAiChatModel.builder()
                .genAiClient(genAiClient)
                .defaultOptions(GoogleGenAiChatOptions.builder().model(model).build())
                .build();
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultToolCallbacks(new SyncMcpToolCallbackProvider(mcpSyncClient))
                .build();

        return new Wiring(chatClient, mcpMaintenanceScheduleLookup(mcpSyncClient));
    }

    private static McpSyncClient connectToMcpServer(String mcpServerUrl) {
        try {
            HttpClientSseClientTransport transport = HttpClientSseClientTransport.builder(mcpServerUrl)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            McpSyncClient mcpSyncClient = McpClient.sync(transport)
                    .initializationTimeout(Duration.ofSeconds(5))
                    .build();
            mcpSyncClient.initialize();
            return mcpSyncClient;
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to connect to the MCP server at " + mcpServerUrl, e);
        }
    }

    private static MaintenanceScheduleLookup mcpMaintenanceScheduleLookup(McpSyncClient mcpSyncClient) {
        return machineId -> {
            try {
                McpSchema.CallToolRequest request = McpSchema.CallToolRequest.builder()
                        .name("get_maintenance_schedule")
                        .arguments(Map.of("machineId", machineId.toString()))
                        .build();
                McpSchema.CallToolResult result = mcpSyncClient.callTool(request);
                if (Boolean.TRUE.equals(result.isError()) || result.content().isEmpty()) {
                    return Optional.empty();
                }
                if (!(result.content().get(0) instanceof McpSchema.TextContent textContent)) {
                    return Optional.empty();
                }
                JsonNode node = SCHEDULE_JSON_READER.readTree(textContent.text());
                return Optional.of(new ScheduleInfo(
                        LocalDate.parse(node.get("nextServiceDueDate").asText()),
                        node.get("daysUntilDue").asLong()));
            } catch (RuntimeException | IOException e) {
                return Optional.empty();
            }
        };
    }

    @Override
    public AiReportResult generate(UUID reportId, UUID imageId, UUID machineId, String description) {
        ImageFile imageFile = readImage(imageId);
        try {
            GeneratedReport generated = generateWithRetryOnMalformedJson(reportId, imageFile, description);

            Optional<ScheduleInfo> schedule = scheduleLookup.lookup(machineId);
            Severity severity = schedule
                    .map(s -> escalateSeverityIfOverdue(generated.severity(), s.daysUntilDue()))
                    .orElse(generated.severity());
            LocalDate nextServiceDate = schedule
                    .map(s -> earlierOf(generated.nextServiceDate(), s.nextServiceDueDate()))
                    .orElse(generated.nextServiceDate());

            return new AiReportResult(imageId, generated.report(), severity, generated.recommendations(), nextServiceDate);
        } catch (AiReportException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiReportException("Gemini failed to generate a report for report " + reportId, e);
        }
    }

    private GeneratedReport generateWithRetryOnMalformedJson(UUID reportId, ImageFile imageFile, String description) {
        String prompt = REPORT_PROMPT_TEMPLATE.render(Map.of(
                "description", description,
                "format", OUTPUT_CONVERTER.getFormat()));

        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_GENERATE_ATTEMPTS; attempt++) {
            String rawResponse = chatClient.prompt()
                    .user(u -> u.text(prompt).media(imageFile.mimeType(), imageFile.resource()))
                    .call()
                    .content();
            try {
                GeneratedReport generated = rawResponse == null ? null : OUTPUT_CONVERTER.convert(rawResponse);
                if (generated != null) {
                    return generated;
                }
                lastFailure = new AiReportException("Gemini returned an empty response for report " + reportId);
            } catch (RuntimeException e) {
                lastFailure = e;
            }
        }
        throw new AiReportException(
                "Gemini returned no parsable report for report " + reportId
                        + " after " + MAX_GENERATE_ATTEMPTS + " attempts",
                lastFailure);
    }

    static Severity escalateSeverityIfOverdue(Severity aiSeverity, long daysUntilDue) {
        if (daysUntilDue >= 0) {
            return aiSeverity;
        }
        return switch (aiSeverity) {
            case LOW -> Severity.MEDIUM;
            case MEDIUM -> Severity.HIGH;
            case HIGH, CRITICAL -> aiSeverity;
        };
    }

    static LocalDate earlierOf(LocalDate aiSuggested, LocalDate scheduledDueDate) {
        return aiSuggested.isBefore(scheduledDueDate) ? aiSuggested : scheduledDueDate;
    }

    private ImageFile readImage(UUID imageId) {
        for (String extension : List.of("jpg", "png")) {
            Path candidate = imagesDir.resolve(imageId + "." + extension);
            if (Files.isRegularFile(candidate)) {
                try {
                    byte[] data = Files.readAllBytes(candidate);
                    MimeType mimeType = extension.equals("png") ? MimeTypeUtils.IMAGE_PNG : MimeTypeUtils.IMAGE_JPEG;
                    return new ImageFile(mimeType, new ByteArrayResource(data));
                } catch (IOException e) {
                    throw new AiReportException("Failed to read image " + imageId + " from " + candidate, e);
                }
            }
        }
        throw new AiReportException("Image " + imageId + " not found under " + imagesDir);
    }

    private record ImageFile(MimeType mimeType, Resource resource) {
    }

    private record GeneratedReport(
            String report,
            Severity severity,
            List<String> recommendations,
            LocalDate nextServiceDate) {
    }

    private record Wiring(ChatClient chatClient, MaintenanceScheduleLookup scheduleLookup) {
    }

    record ScheduleInfo(LocalDate nextServiceDueDate, long daysUntilDue) {
    }

    @FunctionalInterface
    interface MaintenanceScheduleLookup {
        Optional<ScheduleInfo> lookup(UUID machineId);
    }
}
