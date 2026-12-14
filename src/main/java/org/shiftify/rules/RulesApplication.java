package org.shiftify.rules;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RulesApplication {
    public static void main(String[] args) {
        SpringApplication.run(RulesApplication.class, args);
    }
}
