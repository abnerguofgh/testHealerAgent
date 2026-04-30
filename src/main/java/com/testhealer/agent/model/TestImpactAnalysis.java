package com.testhealer.agent.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 测试影响分析结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestImpactAnalysis {
    
    /**
     * 受影响的测试类
     */
    @Builder.Default
    private List<TestFileImpact> impactedTests = new ArrayList<>();
    
    /**
     * 推理链日志（用于调试和解释）
     */
    @Builder.Default
    private List<String> reasoningChain = new ArrayList<>();
    
    /**
     * 测试文件影响
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TestFileImpact {
        private String testFilePath;
        private String testClassName;
        
        /**
         * 受影响的测试方法
         */
        @Builder.Default
        private List<TestImpact> impacts = new ArrayList<>();
        
        /**
         * 建议的修复策略
         */
        private RepairStrategy suggestedStrategy;
    }
    
    /**
     * 测试方法影响
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TestImpact {
        private String testMethodName;
        private int lineNumber;
        
        /**
         * 影响类型
         */
        private ImpactType impactType;
        
        /**
         * 受影响的原方法签名
         */
        private ChangeAnalysis.MethodSignature affectedMethod;
        
        /**
         * 建议的替换方法（如果有）
         */
        private ChangeAnalysis.MethodSignature suggestedReplacement;
        
        /**
         * Mock语句的代码片段
         */
        private String mockCodeSnippet;
        
        /**
         * 修复建议描述
         */
        private String repairSuggestion;
    }
    
    /**
     * 影响类型
     */
    public enum ImpactType {
        MOCK_METHOD_CALL,      // Mock的方法调用
        ASSERTION_CALL,        // 断言中的方法调用
        SETUP_METHOD_CALL,     // Setup中的方法调用
        DIRECT_INVOCATION,     // 直接调用
        IMPORT_STATEMENT       // 导入语句
    }
    
    /**
     * 修复策略
     */
    public enum RepairStrategy {
        REPLACE_MOCK,          // 替换Mock路径
        UPDATE_ASSERTION,      // 更新断言
        REMOVE_TEST,           // 移除测试（方法已废弃）
        MANUAL_REVIEW,         // 需要人工审查
        AUTO_GENERATE          // 自动生成新测试
    }
}
