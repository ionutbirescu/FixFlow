package com.fixflow.read;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Scans {@code com.fixflow} so {@code MockAiReportService} ({@code mock} profile) and
 * {@code GeminiAiReportService} ({@code gemini} profile) are discovered alongside {@code s2-read}.
 */
@SpringBootApplication(scanBasePackages = "com.fixflow")
public class ReadServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReadServerApplication.class, args);
    }
}
