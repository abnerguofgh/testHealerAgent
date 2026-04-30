package com.testhealer.agent.validation;

import com.testhealer.agent.model.RepairResult;
import com.testhealer.agent.repair.TestRepairer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 测试验证器
 * 执行测试并验证修复结果，支持重试机制
 */
@Slf4j
@Component
public class TestValidator {
    
    private static final int MAX_RETRY_COUNT = 2;
    private static final long TEST_TIMEOUT_MS = 60000; // 60秒超时
    
    private final TestRepairer testRepairer;
    
    public TestValidator(TestRepairer testRepairer) {
        this.testRepairer = testRepairer;
    }
    
    /**
     * 验证修复结果
     *
     * @param repairResult 修复结果
     * @param projectRootPath 项目根路径
     * @return 验证后的修复结果
     */
    public RepairResult validateRepair(RepairResult repairResult, String projectRootPath) {
        log.info("开始验证修复结果: {}", repairResult.getTestFilePath());
        
        int retryCount = 0;
        RepairResult currentResult = repairResult;
        
        while (retryCount <= MAX_RETRY_COUNT) {
            if (retryCount > 0) {
                log.info("第 {} 次重试修复...", retryCount);
                currentResult.setRetryCount(retryCount);
            }
            
            // 执行测试
            RepairResult.TestExecutionResult executionResult = 
                    executeTests(currentResult.getTestFilePath(), projectRootPath);
            
            currentResult.setExecutionResult(executionResult);
            
            if (executionResult.isPassed()) {
                log.info("测试通过！修复成功");
                currentResult.setSuccess(true);
                return currentResult;
            } else {
                log.warn("测试失败: {}", executionResult.getFailureMessages());
                
                if (retryCount < MAX_RETRY_COUNT) {
                    // 尝试再次修复
                    log.info("尝试再次修复...");
                    // TODO: 调用 AI 生成更智能的修复补丁
                    
                    retryCount++;
                } else {
                    // 达到最大重试次数，回滚
                    log.error("达到最大重试次数，执行回滚");
                    
                    if (currentResult.getRollbackInfo() != null &&
                        currentResult.getRollbackInfo().getBackupFilePath() != null) {
                        
                        boolean rolledBack = testRepairer.restoreBackup(
                                currentResult.getRollbackInfo().getBackupFilePath(),
                                currentResult.getTestFilePath());
                        
                        if (rolledBack) {
                            currentResult.getRollbackInfo().setRolledBack(true);
                            currentResult.getRollbackInfo().setRollbackReason(
                                    "修复后测试仍然失败，已回滚到原始状态");
                        }
                    }
                    
                    currentResult.setSuccess(false);
                    currentResult.setErrorMessage(
                            String.format("经过 %d 次重试后测试仍然失败", MAX_RETRY_COUNT));
                    
                    // 生成人工干预建议
                    currentResult.setManualInterventionSuggestion(
                            generateManualInterventionSuggestion(currentResult));
                    
                    return currentResult;
                }
            }
        }
        
        return currentResult;
    }
    
    /**
     * 执行测试
     */
    private RepairResult.TestExecutionResult executeTests(String testFilePath, 
                                                          String projectRootPath) {
        
        log.info("执行测试: {}", testFilePath);
        
        long startTime = System.currentTimeMillis();
        
        try {
            // 提取测试类名
            String testClassName = extractTestClassName(testFilePath);
            
            // 构建 Maven 测试命令
            String mavenCommand = buildMavenTestCommand(testClassName, projectRootPath);
            
            // 执行测试
            ProcessBuilder processBuilder = new ProcessBuilder();
            processBuilder.command("bash", "-c", mavenCommand);
            processBuilder.directory(Paths.get(projectRootPath).toFile());
            processBuilder.redirectErrorStream(true);
            
            Process process = processBuilder.start();
            
            // 读取输出
            List<String> failureMessages = new ArrayList<>();
            StringBuilder output = new StringBuilder();
            
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                    
                    // 捕获失败信息
                    if (line.contains("FAILURE") || line.contains("FAILED")) {
                        failureMessages.add(line.trim());
                    }
                }
            }
            
            // 等待进程完成，设置超时
            boolean completed = process.waitFor(TEST_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            
            if (!completed) {
                process.destroyForcibly();
                log.error("测试执行超时");
                
                return RepairResult.TestExecutionResult.builder()
                        .passed(false)
                        .failureMessages(List.of("测试执行超时"))
                        .executionTimeMs(TEST_TIMEOUT_MS)
                        .build();
            }
            
            int exitCode = process.exitValue();
            long executionTime = System.currentTimeMillis() - startTime;
            
            // 解析测试结果
            boolean passed = exitCode == 0;
            
            // 统计测试数量（简化实现，实际应该解析 Surefire 报告）
            int totalTests = parseTotalTests(output.toString());
            int failedTests = passed ? 0 : failureMessages.size();
            int passedTests = totalTests - failedTests;
            
            log.info("测试执行完成 - 通过: {}, 失败: {}, 耗时: {}ms", 
                    passedTests, failedTests, executionTime);
            
            return RepairResult.TestExecutionResult.builder()
                    .passed(passed)
                    .totalTests(totalTests)
                    .passedTests(passedTests)
                    .failedTests(failedTests)
                    .failureMessages(failureMessages)
                    .executionTimeMs(executionTime)
                    .build();
            
        } catch (Exception e) {
            log.error("执行测试失败", e);
            
            long executionTime = System.currentTimeMillis() - startTime;
            
            return RepairResult.TestExecutionResult.builder()
                    .passed(false)
                    .failureMessages(List.of("测试执行异常: " + e.getMessage()))
                    .executionTimeMs(executionTime)
                    .build();
        }
    }
    
    /**
     * 构建 Maven 测试命令
     */
    private String buildMavenTestCommand(String testClassName, String projectRootPath) {
        // 检查是否是 Maven 项目
        Path pomPath = Paths.get(projectRootPath, "pom.xml");
        
        if (java.nio.file.Files.exists(pomPath)) {
            // Maven 项目
            return String.format("mvn test -Dtest=%s -q", testClassName);
        } else {
            // Gradle 项目或其他
            Path gradlePath = Paths.get(projectRootPath, "build.gradle");
            if (java.nio.file.Files.exists(gradlePath)) {
                return String.format("gradle test --tests %s", testClassName);
            }
        }
        
        throw new IllegalStateException("未找到构建文件（pom.xml 或 build.gradle）");
    }
    
    /**
     * 从文件路径提取测试类名
     */
    private String extractTestClassName(String testFilePath) {
        Path path = Paths.get(testFilePath);
        String fileName = path.getFileName().toString();
        
        if (fileName.endsWith(".java")) {
            return fileName.substring(0, fileName.length() - 5);
        }
        
        return fileName;
    }
    
    /**
     * 解析测试总数
     */
    private int parseTotalTests(String output) {
        // 简化实现：从 Maven Surefire 输出中解析
        // 例如: "Tests run: 5, Failures: 0, Errors: 0, Skipped: 0"
        
        String[] lines = output.split("\n");
        for (String line : lines) {
            if (line.contains("Tests run:")) {
                try {
                    String[] parts = line.split(",");
                    String testsRunPart = parts[0].trim();
                    String numberStr = testsRunPart.replaceAll("[^0-9]", "");
                    return Integer.parseInt(numberStr);
                } catch (Exception e) {
                    log.warn("解析测试数量失败", e);
                }
            }
        }
        
        return 0;
    }
    
    /**
     * 生成人工干预建议
     */
    private String generateManualInterventionSuggestion(RepairResult result) {
        StringBuilder suggestion = new StringBuilder();
        
        suggestion.append("=== 需要人工干预 ===\n\n");
        
        if (result.getExecutionResult() != null) {
            suggestion.append("测试执行结果:\n");
            suggestion.append(String.format("  - 总测试数: %d\n", 
                    result.getExecutionResult().getTotalTests()));
            suggestion.append(String.format("  - 通过: %d\n", 
                    result.getExecutionResult().getPassedTests()));
            suggestion.append(String.format("  - 失败: %d\n", 
                    result.getExecutionResult().getFailedTests()));
            
            if (!result.getExecutionResult().getFailureMessages().isEmpty()) {
                suggestion.append("\n失败信息:\n");
                for (String msg : result.getExecutionResult().getFailureMessages()) {
                    suggestion.append("  ").append(msg).append("\n");
                }
            }
        }
        
        suggestion.append("\n建议操作:\n");
        suggestion.append("1. 检查测试代码中的 Mock 配置是否正确\n");
        suggestion.append("2. 验证方法签名变更是否需要更新测试逻辑\n");
        suggestion.append("3. 考虑是否需要重写受影响的测试用例\n");
        suggestion.append("4. 如果功能已废弃，可以安全删除相关测试\n");
        
        return suggestion.toString();
    }
}
