package com.testhealer.agent.service;

import com.testhealer.agent.analyzer.ChangeAnalyzer;
import com.testhealer.agent.engine.ImpactReasoningEngine;
import com.testhealer.agent.git.GitDiffAnalyzer;
import com.testhealer.agent.model.ChangeAnalysis;
import com.testhealer.agent.model.RepairResult;
import com.testhealer.agent.model.TestImpactAnalysis;
import com.testhealer.agent.repair.TestRepairer;
import com.testhealer.agent.validation.TestValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * TestHealer 核心服务
 * 协调整个测试修复流程
 */
@Slf4j
@Service
public class TestHealerService {
    
    private final GitDiffAnalyzer gitDiffAnalyzer;
    private final ChangeAnalyzer changeAnalyzer;
    private final ImpactReasoningEngine impactReasoningEngine;
    private final TestRepairer testRepairer;
    private final TestValidator testValidator;
    
    public TestHealerService(GitDiffAnalyzer gitDiffAnalyzer,
                            ChangeAnalyzer changeAnalyzer,
                            ImpactReasoningEngine impactReasoningEngine,
                            TestRepairer testRepairer,
                            TestValidator testValidator) {
        this.gitDiffAnalyzer = gitDiffAnalyzer;
        this.changeAnalyzer = changeAnalyzer;
        this.impactReasoningEngine = impactReasoningEngine;
        this.testRepairer = testRepairer;
        this.testValidator = testValidator;
    }
    
    /**
     * 修复指定 commit 导致的测试断裂
     *
     * @param repoPath Git 仓库路径
     * @param commitHash Commit hash
     * @param projectRootPath 项目根路径
     * @return 修复结果列表
     */
    public List<RepairResult> healTestsForCommit(String repoPath, 
                                                 String commitHash, 
                                                 String projectRootPath) {
        
        log.info("========== 开始 TestHealer 修复流程 ==========");
        log.info("仓库路径: {}", repoPath);
        log.info("Commit: {}", commitHash);
        log.info("项目路径: {}", projectRootPath);
        
        try {
            // Step 1: 分析 Git 变更
            log.info("Step 1: 分析 Git 变更...");
            List<ChangeAnalysis> changeAnalyses = 
                    gitDiffAnalyzer.analyzeCommit(repoPath, commitHash);
            
            if (changeAnalyses.isEmpty()) {
                log.info("未发现 Java 文件变更");
                return new ArrayList<>();
            }
            
            // Step 2-4: 对每个变更文件进行处理
            List<RepairResult> allResults = new ArrayList<>();
            
            for (ChangeAnalysis changeAnalysis : changeAnalyses) {
                log.info("\n处理变更文件: {}", changeAnalysis.getClassName());
                
                // Step 2: 影响面推理
                log.info("Step 2: 分析测试影响...");
                TestImpactAnalysis impactAnalysis = impactReasoningEngine.analyzeImpact(
                        changeAnalysis, projectRootPath);
                
                if (impactAnalysis.getImpactedTests().isEmpty()) {
                    log.info("未找到受影响的测试");
                    continue;
                }
                
                log.info("发现 {} 个受影响的测试文件", 
                        impactAnalysis.getImpactedTests().size());
                
                // 打印推理链
                for (String reasoning : impactAnalysis.getReasoningChain()) {
                    log.info("  推理: {}", reasoning);
                }
                
                // Step 3 & 4: 修复和验证每个受影响的测试文件
                for (TestImpactAnalysis.TestFileImpact testImpact : 
                        impactAnalysis.getImpactedTests()) {
                    
                    log.info("\nStep 3: 修复测试文件: {}", testImpact.getTestFilePath());
                    log.info("  修复策略: {}", testImpact.getSuggestedStrategy());
                    
                    // 执行修复
                    RepairResult repairResult = testRepairer.repairTest(
                            testImpact, changeAnalysis);
                    
                    if (!repairResult.isSuccess()) {
                        log.error("  修复失败: {}", repairResult.getErrorMessage());
                        allResults.add(repairResult);
                        continue;
                    }
                    
                    log.info("Step 4: 验证修复结果...");
                    
                    // 验证修复
                    RepairResult validatedResult = testValidator.validateRepair(
                            repairResult, projectRootPath);
                    
                    allResults.add(validatedResult);
                    
                    if (validatedResult.isSuccess()) {
                        log.info("  ✓ 修复成功！");
                    } else {
                        log.error("  ✗ 修复失败: {}", validatedResult.getErrorMessage());
                        if (validatedResult.getManualInterventionSuggestion() != null) {
                            log.error(validatedResult.getManualInterventionSuggestion());
                        }
                    }
                }
            }
            
            // 汇总结果
            long successCount = allResults.stream()
                    .filter(RepairResult::isSuccess)
                    .count();
            
            log.info("\n========== TestHealer 修复流程完成 ==========");
            log.info("总计处理: {} 个测试文件", allResults.size());
            log.info("成功修复: {} 个", successCount);
            log.info("修复失败: {} 个", allResults.size() - successCount);
            
            return allResults;
            
        } catch (Exception e) {
            log.error("TestHealer 修复流程异常", e);
            throw new RuntimeException("TestHealer 修复失败", e);
        }
    }
    
    /**
     * 修复工作区的未提交变更导致的测试问题
     *
     * @param repoPath Git 仓库路径
     * @param projectRootPath 项目根路径
     * @return 修复结果列表
     */
    public List<RepairResult> healTestsForWorkingTree(String repoPath, 
                                                      String projectRootPath) {
        
        log.info("开始分析工作区变更...");
        
        try {
            // 获取工作区变更
            List<ChangeAnalysis> changeAnalyses = 
                    gitDiffAnalyzer.analyzeWorkingTreeChanges(repoPath);
            
            if (changeAnalyses.isEmpty()) {
                log.info("工作区没有未提交的 Java 文件变更");
                return new ArrayList<>();
            }
            
            // 使用最新的 commit hash（HEAD）
            String headCommit = "WORKING_TREE";
            
            List<RepairResult> allResults = new ArrayList<>();
            
            for (ChangeAnalysis changeAnalysis : changeAnalyses) {
                // 对于工作区变更，需要比较旧版本和新版本
                // 这里简化处理，实际应该从 Git 对象数据库中获取旧版本
                
                TestImpactAnalysis impactAnalysis = impactReasoningEngine.analyzeImpact(
                        changeAnalysis, projectRootPath);
                
                for (TestImpactAnalysis.TestFileImpact testImpact : 
                        impactAnalysis.getImpactedTests()) {
                    
                    RepairResult repairResult = testRepairer.repairTest(
                            testImpact, changeAnalysis);
                    
                    if (repairResult.isSuccess()) {
                        RepairResult validatedResult = testValidator.validateRepair(
                                repairResult, projectRootPath);
                        allResults.add(validatedResult);
                    } else {
                        allResults.add(repairResult);
                    }
                }
            }
            
            return allResults;
            
        } catch (Exception e) {
            log.error("工作区修复失败", e);
            throw new RuntimeException("Failed to heal working tree tests", e);
        }
    }
}
