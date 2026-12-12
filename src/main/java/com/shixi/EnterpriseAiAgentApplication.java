package com.shixi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class EnterpriseAiAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(EnterpriseAiAgentApplication.class, args);
    }

}
