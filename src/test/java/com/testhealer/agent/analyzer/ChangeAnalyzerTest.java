package com.testhealer.agent.analyzer;

import com.testhealer.agent.model.ChangeAnalysis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ChangeAnalyzer 单元测试
 */
@SpringBootTest
class ChangeAnalyzerTest {
    
    @Autowired
    private ChangeAnalyzer changeAnalyzer;
    
    @Test
    void testAnalyzeMethodChanges() throws Exception {
        // 创建临时测试文件
        Path oldFile = Files.createTempFile("OldService", ".java");
        Path newFile = Files.createTempFile("NewService", ".java");
        
        String oldCode = """
                public class OldService {
                    public String findByPhone(String phone) {
                        return null;
                    }
                    
                    public void deleteById(Long id) {
                    }
                }
                """;
        
        String newCode = """
                public class NewService {
                    public String findByEmail(String email) {
                        return null;
                    }
                    
                    public void deleteById(Long id) {
                    }
                    
                    public void archive(Long id) {
                    }
                }
                """;
        
        Files.writeString(oldFile, oldCode);
        Files.writeString(newFile, newCode);
        
        // 执行分析
        ChangeAnalysis analysis = changeAnalyzer.analyzeMethodChanges(
                oldFile.toString(), newFile.toString());
        
        // 验证结果
        assertNotNull(analysis);
        assertEquals(1, analysis.getDeletedMethods().size());
        assertEquals("findByPhone", analysis.getDeletedMethods().get(0).getMethodName());
        
        assertEquals(2, analysis.getAddedMethods().size());
        
        assertEquals(1, analysis.getRenamedMethods().size());
        assertEquals("findByPhone", 
                analysis.getRenamedMethods().get(0).getOldMethod().getMethodName());
        assertEquals("findByEmail", 
                analysis.getRenamedMethods().get(0).getNewMethod().getMethodName());
        
        // 清理临时文件
        Files.delete(oldFile);
        Files.delete(newFile);
    }
    
    @Test
    void testParseMethods() throws Exception {
        Path testFile = Files.createTempFile("TestService", ".java");
        
        String code = """
                public class TestService {
                    public String getName() {
                        return "test";
                    }
                    
                    private void setName(String name) {
                    }
                    
                    protected static int getCount() {
                        return 0;
                    }
                }
                """;
        
        Files.writeString(testFile, code);
        
        ChangeAnalysis analysis = changeAnalyzer.analyzeMethodChanges(
                testFile.toString(), testFile.toString());
        
        assertNotNull(analysis);
        assertEquals(3, analysis.getAddedMethods().size());
        
        Files.delete(testFile);
    }
}
