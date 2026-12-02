package com.fixflow.mcp.tool;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpToolConfig {

    @Bean
    public ToolCallbackProvider machineAndReportTools(MachineTools machineTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(machineTools)
                .build();
    }
}
