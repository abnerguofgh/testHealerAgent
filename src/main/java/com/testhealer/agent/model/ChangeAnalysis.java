package com.testhealer.agent.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 代码变更分析结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChangeAnalysis {
    
    /**
     * 被删除的方法列表
     */
    @Builder.Default
    private List<MethodSignature> deletedMethods = new ArrayList<>();
    
    /**
     * 被重命名的方法列表 (旧方法 -> 新方法)
     */
    @Builder.Default
    private List<MethodRename> renamedMethods = new ArrayList<>();
    
    /**
     * 新增的方法列表
     */
    @Builder.Default
    private List<MethodSignature> addedMethods = new ArrayList<>();
    
    /**
     * 修改的方法列表（签名变更）
     */
    @Builder.Default
    private List<MethodModification> modifiedMethods = new ArrayList<>();
    
    /**
     * 变更的类名
     */
    private String className;
    
    /**
     * 变更的文件路径
     */
    private String filePath;
    
    /**
     * Git commit hash
     */
    private String commitHash;
    
    /**
     * 方法签名
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MethodSignature {
        private String methodName;
        private String returnType;
        private List<String> parameters;
        private String visibility; // public, private, protected
        private boolean isStatic;
        
        public String getFullSignature() {
            StringBuilder sb = new StringBuilder();
            if (visibility != null) {
                sb.append(visibility).append(" ");
            }
            if (isStatic) {
                sb.append("static ");
            }
            sb.append(returnType).append(" ").append(methodName);
            sb.append("(");
            if (parameters != null && !parameters.isEmpty()) {
                sb.append(String.join(", ", parameters));
            }
            sb.append(")");
            return sb.toString();
        }
    }
    
    /**
     * 方法重命名
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MethodRename {
        private MethodSignature oldMethod;
        private MethodSignature newMethod;
        private double similarityScore; // 相似度评分 0-1
    }
    
    /**
     * 方法修改
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MethodModification {
        private MethodSignature oldSignature;
        private MethodSignature newSignature;
        private List<String> changedParameters;
    }
}
