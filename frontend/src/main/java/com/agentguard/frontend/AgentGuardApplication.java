package com.agentguard.frontend;

import com.agentguard.frontend.config.BackendProperties;
import com.vaadin.flow.theme.Theme;
import com.vaadin.flow.component.page.AppShellConfigurator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@Theme("agentguard")
@EnableConfigurationProperties(BackendProperties.class)
public class AgentGuardApplication implements AppShellConfigurator {

    public static void main(String[] args) {
        SpringApplication.run(AgentGuardApplication.class, args);
    }
}
