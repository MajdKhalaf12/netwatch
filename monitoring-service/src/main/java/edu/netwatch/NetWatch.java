package edu.netwatch;

import edu.netwatch.config.Settings;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(Settings.class)
public class NetWatch {
    public static void main(String[] args) {
        SpringApplication.run(NetWatch.class, args);
    }
}
