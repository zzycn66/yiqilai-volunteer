package com.yiqilai.volunteer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class YiqilaiApplication {
    public static void main(String[] args) {
        SpringApplication.run(YiqilaiApplication.class, args);
    }
}
