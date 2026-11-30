package com.fixflow.read.report;

import com.fixflow.contracts.api.PageResponse;
import com.fixflow.contracts.api.ReportDetailDto;
import com.fixflow.contracts.api.ReportSummaryDto;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.read.error.ResourceNotFoundException;
import com.fixflow.read.report.ReportQueryRepository.ReportFilter;
import com.fixflow.read.security.AuthenticatedUser;
import com.fixflow.read.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Serves {@code GET /reports} and {@code GET /reports/{id}} on S2.
 */
@RestController
@RequestMapping("/reports")
public class ReportController {

    private static final int MAX_PAGE_SIZE = 100;

    private final ReportQueryRepository reportQueryRepository;
    private final CurrentUser currentUser;

    public ReportController(ReportQueryRepository reportQueryRepository, CurrentUser currentUser) {
        this.reportQueryRepository = reportQueryRepository;
        this.currentUser = currentUser;
    }

    @GetMapping
    public PageResponse<ReportSummaryDto> listReports(
            @RequestParam(required = false) ReportStatus status,
            @RequestParam(required = false) UUID machineId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }

        AuthenticatedUser user = currentUser.get();
        UUID scopedUserId = user.isManager() ? null : user.userId();

        return reportQueryRepository.findReports(
                new ReportFilter(status, machineId, from, to, scopedUserId, page, size));
    }

    @GetMapping("/{id}")
    public ReportDetailDto getReport(@PathVariable UUID id) {
        AuthenticatedUser user = currentUser.get();
        ReportDetailDto report = reportQueryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Report", id));

        if (!user.isManager() && !report.userId().equals(user.userId())) {
            throw new ResourceNotFoundException("Report", id);
        }

        return report;
    }
}
