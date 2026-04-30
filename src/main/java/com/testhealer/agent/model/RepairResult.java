package com.testhealer.agent.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 修复结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RepairResult {
    
    /**
     * 是否修复成功
     */
    private boolean success;
    
    /**
     * 修复的文件路径
     */
    private String testFilePath;
    
    /**
     * 修复的描述
     */
    private String repairDescription;
    
    /**
     * 修复的代码变更
     */
    private List<CodeChange> codeChanges;
    
    /**
     * 测试执行结果（修复后）
     */
    private TestExecutionResult executionResult;
    
    /**
     * 重试次数
     */
    private int retryCount;
    
    /**
     * 错误信息（如果失败）
     */
    private String errorMessage;
    
    /**
     * 回滚信息
     */
    private RollbackInfo rollbackInfo;
    
    /**
     * 人工干预建议
     */
    private String manualInterventionSuggestion;
    
    /**
     * 代码变更
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CodeChange {
        private int lineNumber;
        private String oldCode;
        private String newCode;
        private ChangeType changeType;
        
        public enum ChangeType {
            REPLACE,
            DELETE,
            INSERT
        }
    }
    
    /**
     * 测试执行结果
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TestExecutionResult {
        private boolean passed;
        private int totalTests;
        private int passedTests;
        private int failedTests;
        private List<String> failureMessages;
        private long executionTimeMs;
    }
    
    /**
     * 回滚信息
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RollbackInfo {
        private boolean rolledBack;
        private String backupFilePath;
        private String rollbackReason;
    }
}
