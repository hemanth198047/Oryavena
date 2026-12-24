package com.oryavena;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class OryavenaApplication {
    public static void main(String[] args) {
        SpringApplication.run(OryavenaApplication.class, args);
    }
}
