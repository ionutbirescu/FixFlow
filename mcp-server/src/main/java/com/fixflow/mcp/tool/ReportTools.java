package com.fixflow.mcp.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ReportTools {

    private final ReportQueryRepository reportQueryRepository;

    public ReportTools(ReportQueryRepository reportQueryRepository) {
        this.reportQueryRepository = reportQueryRepository;
    }

    @Tool(name = "get_open_reports", description = "Get a machine's reports that are still pending, newest first")
    public List<OpenReportSummary> getOpenReports(@ToolParam(description = "UUID of the machine") UUID machineId) {
        return reportQueryRepository.findOpenByMachineId(machineId);
    }
}
