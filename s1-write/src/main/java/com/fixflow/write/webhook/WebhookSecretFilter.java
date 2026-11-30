package com.fixflow.write.webhook;

import com.fixflow.contracts.webhook.ReportReadyWebhook;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Authenticates S2's calls to {@code /internal/**}: a request whose {@value ReportReadyWebhook#SECRET_HEADER}
 * header equals {@code WEBHOOK_SECRET} becomes the {@code WEBHOOK} principal. Anything else stays anonymous
 * and gets {@code 401} from the security chain.
 */
public class WebhookSecretFilter extends OncePerRequestFilter {

    public static final String ROLE = "WEBHOOK";

    private final byte[] secret;

    public WebhookSecretFilter(WebhookProperties properties) {
        this.secret = properties.secret().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String sent = request.getHeader(ReportReadyWebhook.SECRET_HEADER);
        // Constant-time comparison, so the response time doesn't reveal how much of the secret matched
        if (sent != null && MessageDigest.isEqual(secret, sent.getBytes(StandardCharsets.UTF_8))) {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "s2-read", null, AuthorityUtils.createAuthorityList("ROLE_" + ROLE)));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
