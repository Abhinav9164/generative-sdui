package dev.sdui;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SduiApplication {
    public static void main(String[] args) {
        SpringApplication.run(SduiApplication.class, args);
    }
}
