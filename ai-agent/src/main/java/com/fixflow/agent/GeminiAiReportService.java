package com.fixflow.agent;

import com.fixflow.contracts.ai.AiReportException;
import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.model.Severity;
import com.google.genai.Client;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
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
import java.util.UUID;

@Service
@Profile("gemini")
public class GeminiAiReportService implements AiReportService {

    private static final PromptTemplate REPORT_PROMPT_TEMPLATE =
            new PromptTemplate(new ClassPathResource("prompts/report.st"));
    private static final BeanOutputConverter<GeneratedReport> OUTPUT_CONVERTER =
            new BeanOutputConverter<>(GeneratedReport.class);

    private final ChatClient chatClient;
    private final Path imagesDir;

    public GeminiAiReportService(
            @Value("${GEMINI_API_KEY:}") String apiKey,
            @Value("${fixflow.gemini.model:gemini-2.0-flash}") String model,
            @Value("${fixflow.mcp.url:http://localhost:8090}") String mcpServerUrl,
            @Value("${fixflow.images.dir:/data/images}") String imagesDir) {
        this(buildChatClient(apiKey, model, mcpServerUrl), imagesDir);
    }

    GeminiAiReportService(ChatClient chatClient, String imagesDir) {
        this.chatClient = chatClient;
        this.imagesDir = Path.of(imagesDir);
    }

    private static ChatClient buildChatClient(String apiKey, String model, String mcpServerUrl) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY must be set when the gemini profile is active");
        }
        Client genAiClient = Client.builder().apiKey(apiKey).build();
        GoogleGenAiChatModel chatModel = GoogleGenAiChatModel.builder()
                .genAiClient(genAiClient)
                .defaultOptions(GoogleGenAiChatOptions.builder().model(model).build())
                .build();
        return ChatClient.builder(chatModel)
                .defaultToolCallbacks(connectToMcpServer(mcpServerUrl))
                .build();
    }

    private static SyncMcpToolCallbackProvider connectToMcpServer(String mcpServerUrl) {
        try {
            HttpClientSseClientTransport transport = HttpClientSseClientTransport.builder(mcpServerUrl)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            McpSyncClient mcpSyncClient = McpClient.sync(transport)
                    .initializationTimeout(Duration.ofSeconds(5))
                    .build();
            mcpSyncClient.initialize();
            return new SyncMcpToolCallbackProvider(mcpSyncClient);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to connect to the MCP server at " + mcpServerUrl, e);
        }
    }

    @Override
    public AiReportResult generate(UUID reportId, UUID imageId, UUID machineId, String description) {
        ImageFile imageFile = readImage(imageId);
        try {
            String prompt = REPORT_PROMPT_TEMPLATE.render(Map.of(
                    "description", description,
                    "format", OUTPUT_CONVERTER.getFormat()));

            String rawResponse = chatClient.prompt()
                    .user(u -> u.text(prompt).media(imageFile.mimeType(), imageFile.resource()))
                    .call()
                    .content();

            GeneratedReport generated = rawResponse == null ? null : OUTPUT_CONVERTER.convert(rawResponse);

            if (generated == null) {
                throw new AiReportException("Gemini returned no report for report " + reportId);
            }

            return new AiReportResult(
                    imageId,
                    generated.report(),
                    generated.severity(),
                    generated.recommendations(),
                    generated.nextServiceDate());
        } catch (AiReportException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiReportException("Gemini failed to generate a report for report " + reportId, e);
        }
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
}
