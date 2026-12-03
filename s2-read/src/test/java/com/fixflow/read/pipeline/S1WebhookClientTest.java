package com.fixflow.read.pipeline;

import com.fixflow.contracts.webhook.ReportReadyWebhook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

class S1WebhookClientTest {

    private static final String BASE_URL = "http://localhost:8081";
    private static final String WEBHOOK_URL = BASE_URL + ReportReadyWebhook.PATH;
    private static final String SECRET = "test-webhook-secret";

    private MockRestServiceServer server;
    private S1WebhookClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        S1WebhookProperties properties = new S1WebhookProperties(
                BASE_URL,
                SECRET,
                5000,
                10000,
                3,
                10L);
        client = new S1WebhookClient(builder, properties);
    }

    @Test
    void donePayloadSendsSecretHeaderAndOmitsErrorFieldOn204() {
        UUID reportId = UUID.randomUUID();
        String expectedJson = """
                {"reportId":"%s","status":"DONE"}
                """.formatted(reportId);

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(ReportReadyWebhook.SECRET_HEADER, SECRET))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(expectedJson, JsonCompareMode.STRICT))
                .andRespond(withNoContent());

        client.notifyReportReady(ReportReadyWebhook.done(reportId));

        server.verify();
    }

    @Test
    void failedPayloadSendsStatusFailedAndErrorMessageOn204() {
        UUID reportId = UUID.randomUUID();
        String expectedJson = """
                {"reportId":"%s","status":"FAILED","error":"Mock AI failure"}
                """.formatted(reportId);

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(ReportReadyWebhook.SECRET_HEADER, SECRET))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json(expectedJson, JsonCompareMode.STRICT))
                .andRespond(withNoContent());

        client.notifyReportReady(ReportReadyWebhook.failed(reportId, "Mock AI failure"));

        server.verify();
    }

    @Test
    void transient5xxResponsesRetryAndSucceedOnAttemptThree() {
        UUID reportId = UUID.randomUUID();

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServiceUnavailable());
        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());
        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());

        client.notifyReportReady(ReportReadyWebhook.done(reportId));

        server.verify();
    }

    @Test
    void resourceAccessExceptionRetriesAndSucceedsOnRetry() {
        UUID reportId = UUID.randomUUID();

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(request -> {
                    throw new SocketTimeoutException("Read timed out");
                });
        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withNoContent());

        client.notifyReportReady(ReportReadyWebhook.done(reportId));

        server.verify();
    }

    @Test
    void persistent500FailsAfterFourTotalAttempts() {
        UUID reportId = UUID.randomUUID();

        server.expect(ExpectedCount.times(4), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.notifyReportReady(ReportReadyWebhook.done(reportId)))
                .isInstanceOf(HttpServerErrorException.InternalServerError.class);

        server.verify();
    }

    @Test
    void unauthorized401FailsImmediatelyWithoutRetries() {
        UUID reportId = UUID.randomUUID();

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withUnauthorizedRequest());

        assertThatThrownBy(() -> client.notifyReportReady(ReportReadyWebhook.done(reportId)))
                .isInstanceOf(HttpClientErrorException.Unauthorized.class);

        server.verify();
    }

    @Test
    void notFound404FailsImmediatelyWithoutRetries() {
        UUID reportId = UUID.randomUUID();

        server.expect(ExpectedCount.once(), requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.notifyReportReady(ReportReadyWebhook.done(reportId)))
                .isInstanceOf(HttpClientErrorException.NotFound.class);

        server.verify();
    }

    @Test
    void blankSecretThrowsIllegalStateExceptionBeforeCallingServer() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer localServer = MockRestServiceServer.bindTo(builder).build();
        S1WebhookProperties blankSecretProps = new S1WebhookProperties(BASE_URL, "  ", 5000, 10000, 3, 10L);
        S1WebhookClient clientWithoutSecret = new S1WebhookClient(builder, blankSecretProps);

        assertThatThrownBy(() -> clientWithoutSecret.notifyReportReady(ReportReadyWebhook.done(UUID.randomUUID())))
                .isInstanceOf(IllegalStateException.class);

        localServer.verify();
    }
}
