package com.testhealer.agent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * TestHealer Agent 主启动类
 * 用于自动修复Java单元测试在代码重构后的断裂问题
 */
@SpringBootApplication
public class TestHealerApplication {
    public static void main(String[] args) {
        SpringApplication.run(TestHealerApplication.class, args);
    }
}
