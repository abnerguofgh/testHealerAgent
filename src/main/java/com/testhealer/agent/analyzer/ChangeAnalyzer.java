package com.testhealer.agent.analyzer;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.testhealer.agent.model.ChangeAnalysis;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 代码变更分析器
 * 使用 JavaParser 进行 AST 分析，识别方法级别的变更
 */
@Slf4j
@Component
public class ChangeAnalyzer {
    
    private final JavaParser javaParser = new JavaParser();
    
    /**
     * 分析文件变更，提取方法级别的变更信息
     *
     * @param oldFilePath 旧文件路径（变更前）
     * @param newFilePath 新文件路径（变更后）
     * @return 变更分析结果
     */
    public ChangeAnalysis analyzeMethodChanges(String oldFilePath, String newFilePath) {
        log.info("分析方法变更: {} -> {}", oldFilePath, newFilePath);
        
        try {
            // 解析旧版本和新版本的 Java 文件
            Map<String, ChangeAnalysis.MethodSignature> oldMethods = parseMethods(oldFilePath);
            Map<String, ChangeAnalysis.MethodSignature> newMethods = parseMethods(newFilePath);
            
            if (oldMethods.isEmpty() && newMethods.isEmpty()) {
                log.warn("无法解析文件中的方法");
                return null;
            }
            
            // 比较方法列表
            Set<String> oldMethodNames = oldMethods.keySet();
            Set<String> newMethodNames = newMethods.keySet();
            
            // 找出删除的方法
            List<ChangeAnalysis.MethodSignature> deletedMethods = oldMethodNames.stream()
                    .filter(name -> !newMethodNames.contains(name))
                    .map(oldMethods::get)
                    .collect(Collectors.toList());
            
            // 找出新增的方法
            List<ChangeAnalysis.MethodSignature> addedMethods = newMethodNames.stream()
                    .filter(name -> !oldMethodNames.contains(name))
                    .map(newMethods::get)
                    .collect(Collectors.toList());
            
            // 找出可能重命名的方法
            List<ChangeAnalysis.MethodRename> renamedMethods = detectRenamedMethods(
                    deletedMethods, addedMethods);
            
            // 从重命名列表中移除已匹配的方法
            Set<String> renamedOldMethods = renamedMethods.stream()
                    .map(r -> r.getOldMethod().getMethodName())
                    .collect(Collectors.toSet());
            Set<String> renamedNewMethods = renamedMethods.stream()
                    .map(r -> r.getNewMethod().getMethodName())
                    .collect(Collectors.toSet());
            
            deletedMethods.removeIf(m -> renamedOldMethods.contains(m.getMethodName()));
            addedMethods.removeIf(m -> renamedNewMethods.contains(m.getMethodName()));
            
            // 找出修改的方法（签名变更）
            List<ChangeAnalysis.MethodModification> modifiedMethods = detectModifiedMethods(
                    oldMethods, newMethods);
            
            String className = extractClassName(newFilePath != null ? newFilePath : oldFilePath);
            
            ChangeAnalysis analysis = ChangeAnalysis.builder()
                    .className(className)
                    .filePath(newFilePath != null ? newFilePath : oldFilePath)
                    .deletedMethods(deletedMethods)
                    .addedMethods(addedMethods)
                    .renamedMethods(renamedMethods)
                    .modifiedMethods(modifiedMethods)
                    .build();
            
            log.info("分析完成 - 删除: {}, 新增: {}, 重命名: {}, 修改: {}",
                    deletedMethods.size(), addedMethods.size(), 
                    renamedMethods.size(), modifiedMethods.size());
            
            return analysis;
            
        } catch (Exception e) {
            log.error("分析方法变更失败", e);
            throw new RuntimeException("Failed to analyze method changes", e);
        }
    }
    
    /**
     * 解析 Java 文件中的所有方法
     */
    private Map<String, ChangeAnalysis.MethodSignature> parseMethods(String filePath) {
        Map<String, ChangeAnalysis.MethodSignature> methods = new HashMap<>();
        
        try {
            File file = new File(filePath);
            if (!file.exists()) {
                log.warn("文件不存在: {}", filePath);
                return methods;
            }
            
            String content = new String(Files.readAllBytes(file.toPath()));
            ParseResult<CompilationUnit> result = javaParser.parse(content);
            
            if (result.isSuccessful() && result.getResult().isPresent()) {
                CompilationUnit cu = result.getResult().get();
                
                MethodCollector collector = new MethodCollector();
                collector.visit(cu, null);
                
                methods.putAll(collector.getMethods());
            }
            
        } catch (IOException e) {
            log.error("读取文件失败: {}", filePath, e);
        }
        
        return methods;
    }
    
    /**
     * 检测重命名的方法
     * 基于方法签名相似度进行推断
     */
    private List<ChangeAnalysis.MethodRename> detectRenamedMethods(
            List<ChangeAnalysis.MethodSignature> deletedMethods,
            List<ChangeAnalysis.MethodSignature> addedMethods) {
        
        List<ChangeAnalysis.MethodRename> renames = new ArrayList<>();
        Set<String> matchedOld = new HashSet<>();
        Set<String> matchedNew = new HashSet<>();
        
        for (ChangeAnalysis.MethodSignature deleted : deletedMethods) {
            ChangeAnalysis.MethodSignature bestMatch = null;
            double bestScore = 0.0;
            
            for (ChangeAnalysis.MethodSignature added : addedMethods) {
                if (matchedNew.contains(added.getMethodName())) {
                    continue;
                }
                
                double score = calculateSimilarity(deleted, added);
                if (score > 0.6 && score > bestScore) { // 相似度阈值
                    bestScore = score;
                    bestMatch = added;
                }
            }
            
            if (bestMatch != null) {
                renames.add(ChangeAnalysis.MethodRename.builder()
                        .oldMethod(deleted)
                        .newMethod(bestMatch)
                        .similarityScore(bestScore)
                        .build());
                
                matchedOld.add(deleted.getMethodName());
                matchedNew.add(bestMatch.getMethodName());
            }
        }
        
        return renames;
    }
    
    /**
     * 计算两个方法签名的相似度
     */
    private double calculateSimilarity(ChangeAnalysis.MethodSignature method1, 
                                       ChangeAnalysis.MethodSignature method2) {
        double score = 0.0;
        
        // 返回类型相同
        if (Objects.equals(method1.getReturnType(), method2.getReturnType())) {
            score += 0.3;
        }
        
        // 参数数量相同
        if (method1.getParameters() != null && method2.getParameters() != null &&
                method1.getParameters().size() == method2.getParameters().size()) {
            score += 0.3;
            
            // 参数类型相同
            long matchingParams = Math.min(method1.getParameters().size(), method2.getParameters().size());
            for (int i = 0; i < matchingParams; i++) {
                if (Objects.equals(method1.getParameters().get(i), method2.getParameters().get(i))) {
                    score += 0.4 / matchingParams;
                }
            }
        }
        
        // 可见性相同
        if (Objects.equals(method1.getVisibility(), method2.getVisibility())) {
            score += 0.1;
        }
        
        // 静态状态相同
        if (method1.isStatic() == method2.isStatic()) {
            score += 0.1;
        }
        
        // 方法名相似度（编辑距离）
        String name1 = method1.getMethodName().toLowerCase();
        String name2 = method2.getMethodName().toLowerCase();
        double nameSimilarity = calculateStringSimilarity(name1, name2);
        score += nameSimilarity * 0.2;
        
        return score;
    }
    
    /**
     * 计算字符串相似度（基于编辑距离）
     */
    private double calculateStringSimilarity(String s1, String s2) {
        int distance = levenshteinDistance(s1, s2);
        int maxLen = Math.max(s1.length(), s2.length());
        return maxLen == 0 ? 1.0 : 1.0 - (double) distance / maxLen;
    }
    
    /**
     * Levenshtein 编辑距离算法
     */
    private int levenshteinDistance(String s1, String s2) {
        int[][] dp = new int[s1.length() + 1][s2.length() + 1];
        
        for (int i = 0; i <= s1.length(); i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= s2.length(); j++) {
            dp[0][j] = j;
        }
        
        for (int i = 1; i <= s1.length(); i++) {
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                        dp[i - 1][j - 1] + cost);
            }
        }
        
        return dp[s1.length()][s2.length()];
    }
    
    /**
     * 检测修改的方法
     */
    private List<ChangeAnalysis.MethodModification> detectModifiedMethods(
            Map<String, ChangeAnalysis.MethodSignature> oldMethods,
            Map<String, ChangeAnalysis.MethodSignature> newMethods) {
        
        List<ChangeAnalysis.MethodModification> modifications = new ArrayList<>();
        
        for (Map.Entry<String, ChangeAnalysis.MethodSignature> entry : oldMethods.entrySet()) {
            String methodName = entry.getKey();
            ChangeAnalysis.MethodSignature oldMethod = entry.getValue();
            ChangeAnalysis.MethodSignature newMethod = newMethods.get(methodName);
            
            if (newMethod != null && !areSignaturesEqual(oldMethod, newMethod)) {
                List<String> changedParams = findChangedParameters(oldMethod, newMethod);
                
                modifications.add(ChangeAnalysis.MethodModification.builder()
                        .oldSignature(oldMethod)
                        .newSignature(newMethod)
                        .changedParameters(changedParams)
                        .build());
            }
        }
        
        return modifications;
    }
    
    /**
     * 判断两个方法签名是否相等
     */
    private boolean areSignaturesEqual(ChangeAnalysis.MethodSignature sig1, 
                                       ChangeAnalysis.MethodSignature sig2) {
        return Objects.equals(sig1.getReturnType(), sig2.getReturnType()) &&
                Objects.equals(sig1.getParameters(), sig2.getParameters()) &&
                Objects.equals(sig1.getVisibility(), sig2.getVisibility()) &&
                sig1.isStatic() == sig2.isStatic();
    }
    
    /**
     * 找出变更的参数
     */
    private List<String> findChangedParameters(ChangeAnalysis.MethodSignature oldMethod,
                                               ChangeAnalysis.MethodSignature newMethod) {
        List<String> changed = new ArrayList<>();
        
        List<String> oldParams = oldMethod.getParameters() != null ? 
                oldMethod.getParameters() : Collections.emptyList();
        List<String> newParams = newMethod.getParameters() != null ? 
                newMethod.getParameters() : Collections.emptyList();
        
        int maxSize = Math.max(oldParams.size(), newParams.size());
        for (int i = 0; i < maxSize; i++) {
            String oldParam = i < oldParams.size() ? oldParams.get(i) : null;
            String newParam = i < newParams.size() ? newParams.get(i) : null;
            
            if (!Objects.equals(oldParam, newParam)) {
                changed.add(String.format("参数 %d: %s -> %s", 
                        i + 1, oldParam, newParam));
            }
        }
        
        return changed;
    }
    
    /**
     * 从文件路径提取类名
     */
    private String extractClassName(String filePath) {
        if (filePath == null) {
            return null;
        }
        
        String fileName = Paths.get(filePath).getFileName().toString();
        if (fileName.endsWith(".java")) {
            return fileName.substring(0, fileName.length() - 5);
        }
        
        return fileName;
    }
    
    /**
     * 方法收集器 - AST 访问者
     */
    private static class MethodCollector extends VoidVisitorAdapter<Void> {
        private final Map<String, ChangeAnalysis.MethodSignature> methods = new HashMap<>();
        
        @Override
        public void visit(MethodDeclaration method, Void arg) {
            super.visit(method, arg);
            
            ChangeAnalysis.MethodSignature signature = ChangeAnalysis.MethodSignature.builder()
                    .methodName(method.getNameAsString())
                    .returnType(method.getTypeAsString())
                    .parameters(method.getParameters().stream()
                            .map(p -> p.getTypeAsString())
                            .collect(Collectors.toList()))
                    .visibility(getVisibility(method))
                    .isStatic(method.isStatic())
                    .build();
            
            methods.put(method.getNameAsString(), signature);
        }
        
        private String getVisibility(MethodDeclaration method) {
            if (method.isPublic()) return "public";
            if (method.isPrivate()) return "private";
            if (method.isProtected()) return "protected";
            return "default";
        }
        
        public Map<String, ChangeAnalysis.MethodSignature> getMethods() {
            return methods;
        }
    }
}

