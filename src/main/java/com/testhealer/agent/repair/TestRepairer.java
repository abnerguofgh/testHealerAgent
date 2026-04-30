package com.testhealer.agent.repair;

import com.testhealer.agent.model.ChangeAnalysis;
import com.testhealer.agent.model.RepairResult;
import com.testhealer.agent.model.TestImpactAnalysis;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 测试修复器
 * 自动修改测试代码中的 mock 路径和断言
 */
@Slf4j
@Component
public class TestRepairer {
    
    /**
     * 执行测试修复
     *
     * @param impactAnalysis 影响分析结果
     * @param changeAnalysis 变更分析结果
     * @return 修复结果
     */
    public RepairResult repairTest(TestImpactAnalysis.TestFileImpact impact, 
                                   ChangeAnalysis changeAnalysis) {
        
        log.info("开始修复测试文件: {}", impact.getTestFilePath());
        
        try {
            // Step 1: 备份原文件
            String backupPath = createBackup(impact.getTestFilePath());
            
            // Step 2: 读取测试文件内容
            String content = new String(Files.readAllBytes(Paths.get(impact.getTestFilePath())));
            String originalContent = content;
            
            List<RepairResult.CodeChange> codeChanges = new ArrayList<>();
            
            // Step 3: 根据修复策略执行修复
            switch (impact.getSuggestedStrategy()) {
                case REPLACE_MOCK:
                    codeChanges = replaceMockCalls(content, impact, changeAnalysis);
                    break;
                    
                case UPDATE_ASSERTION:
                    codeChanges = updateAssertions(content, impact, changeAnalysis);
                    break;
                    
                case REMOVE_TEST:
                    codeChanges = removeObsoleteTests(content, impact);
                    break;
                    
                default:
                    log.warn("未知的修复策略: {}", impact.getSuggestedStrategy());
                    return createFailureResult(impact.getTestFilePath(), 
                            "未支持的修复策略");
            }
            
            if (codeChanges.isEmpty()) {
                log.warn("没有生成任何代码变更");
                return createFailureResult(impact.getTestFilePath(), 
                        "未能生成有效的修复");
            }
            
            // Step 4: 写入修复后的文件
            Files.write(Paths.get(impact.getTestFilePath()), content.getBytes());
            
            log.info("修复完成，共应用 {} 处变更", codeChanges.size());
            
            return RepairResult.builder()
                    .success(true)
                    .testFilePath(impact.getTestFilePath())
                    .repairDescription(String.format("应用了 %d 处修复", codeChanges.size()))
                    .codeChanges(codeChanges)
                    .rollbackInfo(RepairResult.RollbackInfo.builder()
                            .rolledBack(false)
                            .backupFilePath(backupPath)
                            .build())
                    .build();
            
        } catch (Exception e) {
            log.error("修复测试失败", e);
            return createFailureResult(impact.getTestFilePath(), 
                    "修复过程异常: " + e.getMessage());
        }
    }
    
    /**
     * 替换 Mock 调用
     */
    private List<RepairResult.CodeChange> replaceMockCalls(
            String content, 
            TestImpactAnalysis.TestFileImpact impact,
            ChangeAnalysis changeAnalysis) {
        
        List<RepairResult.CodeChange> changes = new ArrayList<>();
        String[] lines = content.split("\n");
        StringBuilder newContent = new StringBuilder();
        
        for (TestImpactAnalysis.TestImpact testImpact : impact.getImpacts()) {
            if (testImpact.getSuggestedReplacement() != null &&
                testImpact.getImpactType() == TestImpactAnalysis.ImpactType.MOCK_METHOD_CALL) {
                
                String oldMethodName = testImpact.getAffectedMethod().getMethodName();
                String newMethodName = testImpact.getSuggestedReplacement().getMethodName();
                
                int lineNumber = testImpact.getLineNumber();
                if (lineNumber > 0 && lineNumber <= lines.length) {
                    String oldLine = lines[lineNumber - 1];
                    String newLine = oldLine.replace(oldMethodName, newMethodName);
                    
                    if (!oldLine.equals(newLine)) {
                        changes.add(RepairResult.CodeChange.builder()
                                .lineNumber(lineNumber)
                                .oldCode(oldLine.trim())
                                .newCode(newLine.trim())
                                .changeType(RepairResult.CodeChange.ChangeType.REPLACE)
                                .build());
                        
                        log.info("替换 Mock 调用: {} -> {} (行 {})", 
                                oldMethodName, newMethodName, lineNumber);
                        
                        lines[lineNumber - 1] = newLine;
                    }
                }
            }
        }
        
        // 重新组合内容
        for (int i = 0; i < lines.length; i++) {
            newContent.append(lines[i]);
            if (i < lines.length - 1) {
                newContent.append("\n");
            }
        }
        
        // 更新 content（这里简化处理，实际应该更精细地控制）
        try {
            Files.write(Paths.get(impact.getTestFilePath()), 
                    newContent.toString().getBytes());
        } catch (IOException e) {
            log.error("写入文件失败", e);
        }
        
        return changes;
    }
    
    /**
     * 更新断言
     */
    private List<RepairResult.CodeChange> updateAssertions(
            String content,
            TestImpactAnalysis.TestFileImpact impact,
            ChangeAnalysis changeAnalysis) {
        
        List<RepairResult.CodeChange> changes = new ArrayList<>();
        
        // TODO: 实现断言更新逻辑
        // 这需要根据具体的断言类型和方法签名变更来调整
        
        log.info("更新断言逻辑（待实现）");
        
        return changes;
    }
    
    /**
     * 移除废弃的测试
     */
    private List<RepairResult.CodeChange> removeObsoleteTests(
            String content,
            TestImpactAnalysis.TestFileImpact impact) {
        
        List<RepairResult.CodeChange> changes = new ArrayList<>();
        
        // 为废弃的测试方法添加 @Deprecated 注解和注释
        String[] lines = content.split("\n");
        StringBuilder newContent = new StringBuilder();
        
        for (TestImpactAnalysis.TestImpact testImpact : impact.getImpacts()) {
            int lineNumber = testImpact.getLineNumber();
            
            if (lineNumber > 0 && lineNumber <= lines.length) {
                // 在测试方法前添加废弃标记
                String oldLine = lines[lineNumber - 1];
                
                changes.add(RepairResult.CodeChange.builder()
                        .lineNumber(lineNumber)
                        .oldCode(oldLine.trim())
                        .newCode("// @Deprecated: 测试的方法已被删除\n    @Deprecated\n    " + oldLine.trim())
                        .changeType(RepairResult.CodeChange.ChangeType.INSERT)
                        .build());
            }
        }
        
        // 简化处理：实际应该更精确地插入注解
        log.info("标记废弃测试（简化实现）");
        
        return changes;
    }
    
    /**
     * 使用正则表达式进行智能替换
     */
    private String performSmartReplace(String content, String oldPattern, String newPattern) {
        Pattern pattern = Pattern.compile(oldPattern, Pattern.MULTILINE);
        Matcher matcher = pattern.matcher(content);
        
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(result, newPattern);
        }
        matcher.appendTail(result);
        
        return result.toString();
    }
    
    /**
     * 创建文件备份
     */
    private String createBackup(String filePath) throws IOException {
        Path original = Paths.get(filePath);
        String backupPath = filePath + ".backup." + System.currentTimeMillis();
        Path backup = Paths.get(backupPath);
        
        Files.copy(original, backup, StandardCopyOption.REPLACE_EXISTING);
        
        log.info("创建备份文件: {}", backupPath);
        
        return backupPath;
    }
    
    /**
     * 恢复备份
     */
    public boolean restoreBackup(String backupPath, String originalPath) {
        try {
            Path backup = Paths.get(backupPath);
            Path original = Paths.get(originalPath);
            
            if (Files.exists(backup)) {
                Files.copy(backup, original, StandardCopyOption.REPLACE_EXISTING);
                log.info("已恢复备份: {} -> {}", backupPath, originalPath);
                return true;
            } else {
                log.error("备份文件不存在: {}", backupPath);
                return false;
            }
            
        } catch (IOException e) {
            log.error("恢复备份失败", e);
            return false;
        }
    }
    
    /**
     * 创建失败结果
     */
    private RepairResult createFailureResult(String testFilePath, String errorMessage) {
        return RepairResult.builder()
                .success(false)
                .testFilePath(testFilePath)
                .errorMessage(errorMessage)
                .build();
    }
}
