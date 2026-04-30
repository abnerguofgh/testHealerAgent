package com.testhealer.agent.controller;

import com.testhealer.agent.model.RepairResult;
import com.testhealer.agent.service.TestHealerService;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TestHealer REST API 控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/test-healer")
public class TestHealerController {
    
    private final TestHealerService testHealerService;
    
    public TestHealerController(TestHealerService testHealerService) {
        this.testHealerService = testHealerService;
    }
    
    /**
     * 修复指定 commit 的测试断裂
     *
     * @param request 修复请求
     * @return 修复结果
     */
    @PostMapping("/heal-commit")
    public ResponseEntity<Map<String, Object>> healCommit(@RequestBody HealRequest request) {
        
        log.info("收到修复请求 - Commit: {}, Repo: {}", 
                request.getCommitHash(), request.getRepoPath());
        
        try {
            List<RepairResult> results = testHealerService.healTestsForCommit(
                    request.getRepoPath(),
                    request.getCommitHash(),
                    request.getProjectRootPath() != null ? 
                            request.getProjectRootPath() : request.getRepoPath()
            );
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("totalResults", results.size());
            response.put("successfulRepairs", results.stream()
                    .filter(RepairResult::isSuccess)
                    .count());
            response.put("failedRepairs", results.stream()
                    .filter(r -> !r.isSuccess())
                    .count());
            response.put("results", results);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("修复失败", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("success", false);
            errorResponse.put("error", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }
    
    /**
     * 修复工作区变更的测试问题
     *
     * @param request 修复请求
     * @return 修复结果
     */
    @PostMapping("/heal-working-tree")
    public ResponseEntity<Map<String, Object>> healWorkingTree(@RequestBody WorkingTreeRequest request) {
        
        log.info("收到工作区修复请求 - Repo: {}", request.getRepoPath());
        
        try {
            List<RepairResult> results = testHealerService.healTestsForWorkingTree(
                    request.getRepoPath(),
                    request.getProjectRootPath() != null ? 
                            request.getProjectRootPath() : request.getRepoPath()
            );
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("totalResults", results.size());
            response.put("successfulRepairs", results.stream()
                    .filter(RepairResult::isSuccess)
                    .count());
            response.put("results", results);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("工作区修复失败", e);
            
            Map<String, Object> errorResponse = new HashMap<>();
            errorResponse.put("success", false);
            errorResponse.put("error", e.getMessage());
            
            return ResponseEntity.internalServerError().body(errorResponse);
        }
    }
    
    /**
     * 健康检查端点
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "UP");
        response.put("service", "TestHealer Agent");
        response.put("version", "1.0.0");
        
        return ResponseEntity.ok(response);
    }
    
    /**
     * 获取服务信息
     */
    @GetMapping("/info")
    public ResponseEntity<Map<String, String>> info() {
        Map<String, String> response = new HashMap<>();
        response.put("name", "TestHealer Agent");
        response.put("description", "Java单元测试抗腐化Agent - 自动修复重构后的测试断裂");
        response.put("version", "1.0.0");
        response.put("features", 
                "Git Diff分析, 变更影响推理, 自动Mock修复, 测试验证循环, 回滚机制");
        
        return ResponseEntity.ok(response);
    }
    
    /**
     * 修复请求 DTO
     */
    @Data
    public static class HealRequest {
        private String repoPath;
        private String commitHash;
        private String projectRootPath;
    }
    
    /**
     * 工作区修复请求 DTO
     */
    @Data
    public static class WorkingTreeRequest {
        private String repoPath;
        private String projectRootPath;
    }
}
