package com.apqp;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.apqp")
@MapperScan("com.apqp.**.mapper")
public class ApqpApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApqpApplication.class, args);
    }
}
