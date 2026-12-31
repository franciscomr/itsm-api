package com.enterprise.itsm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ItsmApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(ItsmApiApplication.class, args);
    }
}
