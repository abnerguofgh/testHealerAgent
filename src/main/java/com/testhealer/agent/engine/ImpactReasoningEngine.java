package com.testhealer.agent.engine;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.testhealer.agent.model.ChangeAnalysis;
import com.testhealer.agent.model.TestImpactAnalysis;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 影响面推理引擎
 * 使用 Chain-of-Thought 推理链分析测试代码受变更的影响
 */
@Slf4j
@Component
public class ImpactReasoningEngine {
    
    private final JavaParser javaParser = new JavaParser();
    
    // Mock 语句模式匹配
    private static final Pattern MOCK_PATTERN = Pattern.compile(
            "Mockito\\.when\\((.*?)\\.(.*?)\\((.*?)\\)\\)", 
            Pattern.DOTALL);
    private static final Pattern VERIFY_PATTERN = Pattern.compile(
            "Mockito\\.verify\\((.*?)\\.(.*?)\\((.*?)\\)\\)", 
            Pattern.DOTALL);
    
    /**
     * 分析变更对测试代码的影响
     *
     * @param changeAnalysis 变更分析结果
     * @param projectRootPath 项目根路径
     * @return 测试影响分析结果
     */
    public TestImpactAnalysis analyzeImpact(ChangeAnalysis changeAnalysis, String projectRootPath) {
        log.info("开始分析变更对测试的影响: {}", changeAnalysis.getClassName());
        
        TestImpactAnalysis impactAnalysis = TestImpactAnalysis.builder()
                .reasoningChain(new ArrayList<>())
                .build();
        
        // Step 1: 找到对应的测试文件
        List<String> testFiles = findTestFiles(changeAnalysis.getClassName(), projectRootPath);
        
        if (testFiles.isEmpty()) {
            impactAnalysis.getReasoningChain().add(
                    String.format("未找到类 %s 的测试文件", changeAnalysis.getClassName()));
            log.warn("未找到测试文件: {}", changeAnalysis.getClassName());
            return impactAnalysis;
        }
        
        impactAnalysis.getReasoningChain().add(
                String.format("找到 %d 个相关测试文件: %s", 
                        testFiles.size(), String.join(", ", testFiles)));
        
        // Step 2: 分析每个测试文件
        for (String testFile : testFiles) {
            TestImpactAnalysis.TestFileImpact fileImpact = analyzeTestFile(
                    testFile, changeAnalysis);
            
            if (!fileImpact.getImpacts().isEmpty()) {
                impactAnalysis.getImpactedTests().add(fileImpact);
            }
        }
        
        // Step 3: CoT 推理 - 生成修复建议
        generateRepairSuggestions(impactAnalysis, changeAnalysis);
        
        log.info("影响分析完成，共发现 {} 个受影响的测试文件", 
                impactAnalysis.getImpactedTests().size());
        
        return impactAnalysis;
    }
    
    /**
     * 查找相关的测试文件
     */
    private List<String> findTestFiles(String className, String projectRootPath) {
        List<String> testFiles = new ArrayList<>();
        
        try (Stream<Path> paths = Files.walk(Paths.get(projectRootPath))) {
            testFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        String fileName = p.getFileName().toString();
                        // 匹配 XxxTest.java 或 TestXxx.java
                        return fileName.equals(className + "Test.java") ||
                               fileName.equals("Test" + className + ".java") ||
                               fileName.contains(className);
                    })
                    .map(Path::toString)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            log.error("查找测试文件失败", e);
        }
        
        return testFiles;
    }
    
    /**
     * 分析单个测试文件
     */
    private TestImpactAnalysis.TestFileImpact analyzeTestFile(
            String testFilePath, ChangeAnalysis changeAnalysis) {
        
        TestImpactAnalysis.TestFileImpact fileImpact = TestImpactAnalysis.TestFileImpact.builder()
                .testFilePath(testFilePath)
                .testClassName(extractClassName(testFilePath))
                .impacts(new ArrayList<>())
                .build();
        
        try {
            String content = new String(Files.readAllBytes(Paths.get(testFilePath)));
            ParseResult<CompilationUnit> result = javaParser.parse(content);
            
            if (result.isSuccessful() && result.getResult().isPresent()) {
                CompilationUnit cu = result.getResult().get();
                
                // 收集所有方法调用
                MethodCallCollector collector = new MethodCallCollector();
                collector.visit(cu, null);
                
                // 分析每个方法调用的影响
                for (MethodCallInfo callInfo : collector.getMethodCalls()) {
                    TestImpactAnalysis.TestImpact impact = analyzeMethodCallImpact(
                            callInfo, changeAnalysis, content);
                    
                    if (impact != null) {
                        fileImpact.getImpacts().add(impact);
                    }
                }
                
                // 同时使用正则表达式查找 Mock 语句
                List<TestImpactAnalysis.TestImpact> regexImpacts = 
                        findMockStatementsWithRegex(content, changeAnalysis);
                fileImpact.getImpacts().addAll(regexImpacts);
            }
            
        } catch (IOException e) {
            log.error("读取测试文件失败: {}", testFilePath, e);
        }
        
        return fileImpact;
    }
    
    /**
     * 分析方法调用的影响
     */
    private TestImpactAnalysis.TestImpact analyzeMethodCallImpact(
            MethodCallInfo callInfo, ChangeAnalysis changeAnalysis, String fileContent) {
        
        String calledMethodName = callInfo.getMethodName();
        
        // 检查是否调用了被删除的方法
        Optional<ChangeAnalysis.MethodSignature> deletedMethod = changeAnalysis.getDeletedMethods().stream()
                .filter(m -> m.getMethodName().equals(calledMethodName))
                .findFirst();
        
        if (deletedMethod.isPresent()) {
            return TestImpactAnalysis.TestImpact.builder()
                    .testMethodName(callInfo.getEnclosingMethod())
                    .lineNumber(callInfo.getLineNumber())
                    .impactType(determineImpactType(fileContent, callInfo.getLineNumber()))
                    .affectedMethod(deletedMethod.get())
                    .mockCodeSnippet(extractCodeLine(fileContent, callInfo.getLineNumber()))
                    .repairSuggestion(String.format("方法 %s 已被删除，需要移除或替换相关调用", calledMethodName))
                    .build();
        }
        
        // 检查是否调用了被重命名的方法
        Optional<ChangeAnalysis.MethodRename> renamedMethod = changeAnalysis.getRenamedMethods().stream()
                .filter(r -> r.getOldMethod().getMethodName().equals(calledMethodName))
                .findFirst();
        
        if (renamedMethod.isPresent()) {
            ChangeAnalysis.MethodRename rename = renamedMethod.get();
            return TestImpactAnalysis.TestImpact.builder()
                    .testMethodName(callInfo.getEnclosingMethod())
                    .lineNumber(callInfo.getLineNumber())
                    .impactType(determineImpactType(fileContent, callInfo.getLineNumber()))
                    .affectedMethod(rename.getOldMethod())
                    .suggestedReplacement(rename.getNewMethod())
                    .mockCodeSnippet(extractCodeLine(fileContent, callInfo.getLineNumber()))
                    .repairSuggestion(String.format("方法 %s 已重命名为 %s（相似度: %.2f），建议更新调用",
                            calledMethodName, rename.getNewMethod().getMethodName(), 
                            rename.getSimilarityScore()))
                    .build();
        }
        
        // 检查是否调用了被修改的方法
        Optional<ChangeAnalysis.MethodModification> modifiedMethod = changeAnalysis.getModifiedMethods().stream()
                .filter(m -> m.getOldSignature().getMethodName().equals(calledMethodName))
                .findFirst();
        
        if (modifiedMethod.isPresent()) {
            ChangeAnalysis.MethodModification modification = modifiedMethod.get();
            return TestImpactAnalysis.TestImpact.builder()
                    .testMethodName(callInfo.getEnclosingMethod())
                    .lineNumber(callInfo.getLineNumber())
                    .impactType(determineImpactType(fileContent, callInfo.getLineNumber()))
                    .affectedMethod(modification.getOldSignature())
                    .suggestedReplacement(modification.getNewSignature())
                    .mockCodeSnippet(extractCodeLine(fileContent, callInfo.getLineNumber()))
                    .repairSuggestion(String.format("方法签名已变更: %s", 
                            String.join("; ", modification.getChangedParameters())))
                    .build();
        }
        
        return null;
    }
    
    /**
     * 使用正则表达式查找 Mock 语句
     */
    private List<TestImpactAnalysis.TestImpact> findMockStatementsWithRegex(
            String content, ChangeAnalysis changeAnalysis) {
        
        List<TestImpactAnalysis.TestImpact> impacts = new ArrayList<>();
        String[] lines = content.split("\n");
        
        // 查找 Mockito.when 语句
        Matcher whenMatcher = MOCK_PATTERN.matcher(content);
        while (whenMatcher.find()) {
            String mockObject = whenMatcher.group(1).trim();
            String methodName = whenMatcher.group(2).trim();
            
            // 检查是否匹配被删除或重命名的方法
            Optional<ChangeAnalysis.MethodSignature> affectedMethod = 
                    changeAnalysis.getDeletedMethods().stream()
                            .filter(m -> m.getMethodName().equals(methodName))
                            .findFirst();
            
            if (affectedMethod.isPresent()) {
                int lineNumber = getLineNumber(content, whenMatcher.start());
                impacts.add(TestImpactAnalysis.TestImpact.builder()
                        .testMethodName(findEnclosingMethod(lines, lineNumber))
                        .lineNumber(lineNumber)
                        .impactType(TestImpactAnalysis.ImpactType.MOCK_METHOD_CALL)
                        .affectedMethod(affectedMethod.get())
                        .mockCodeSnippet(whenMatcher.group(0))
                        .repairSuggestion(String.format("Mock 的方法 %s 已被删除", methodName))
                        .build());
            }
        }
        
        return impacts;
    }
    
    /**
     * 生成修复建议
     */
    private void generateRepairSuggestions(TestImpactAnalysis impactAnalysis, 
                                          ChangeAnalysis changeAnalysis) {
        
        for (TestImpactAnalysis.TestFileImpact fileImpact : impactAnalysis.getImpactedTests()) {
            // 统计影响类型
            long mockImpacts = fileImpact.getImpacts().stream()
                    .filter(i -> i.getImpactType() == TestImpactAnalysis.ImpactType.MOCK_METHOD_CALL)
                    .count();
            
            long assertionImpacts = fileImpact.getImpacts().stream()
                    .filter(i -> i.getImpactType() == TestImpactAnalysis.ImpactType.ASSERTION_CALL)
                    .count();
            
            // 根据影响类型确定修复策略
            if (mockImpacts > 0 && hasReplacementMethods(changeAnalysis)) {
                fileImpact.setSuggestedStrategy(TestImpactAnalysis.RepairStrategy.REPLACE_MOCK);
                impactAnalysis.getReasoningChain().add(
                        String.format("测试类 %s: 发现 %d 处 Mock 调用受影响，存在可替换的新方法，建议自动替换",
                                fileImpact.getTestClassName(), mockImpacts));
            } else if (assertionImpacts > 0) {
                fileImpact.setSuggestedStrategy(TestImpactAnalysis.RepairStrategy.UPDATE_ASSERTION);
                impactAnalysis.getReasoningChain().add(
                        String.format("测试类 %s: 发现 %d 处断言受影响，建议更新断言逻辑",
                                fileImpact.getTestClassName(), assertionImpacts));
            } else if (allMethodsDeleted(fileImpact, changeAnalysis)) {
                fileImpact.setSuggestedStrategy(TestImpactAnalysis.RepairStrategy.REMOVE_TEST);
                impactAnalysis.getReasoningChain().add(
                        String.format("测试类 %s: 所有受影响的方法都已被删除且无替代，建议标记为废弃测试",
                                fileImpact.getTestClassName()));
            } else {
                fileImpact.setSuggestedStrategy(TestImpactAnalysis.RepairStrategy.MANUAL_REVIEW);
                impactAnalysis.getReasoningChain().add(
                        String.format("测试类 %s: 影响复杂，需要人工审查",
                                fileImpact.getTestClassName()));
            }
        }
    }
    
    /**
     * 判断是否存在可替换的新方法
     */
    private boolean hasReplacementMethods(ChangeAnalysis changeAnalysis) {
        return !changeAnalysis.getAddedMethods().isEmpty() || 
               !changeAnalysis.getRenamedMethods().isEmpty();
    }
    
    /**
     * 判断是否所有受影响的方法都被删除
     */
    private boolean allMethodsDeleted(TestImpactAnalysis.TestFileImpact fileImpact,
                                     ChangeAnalysis changeAnalysis) {
        Set<String> deletedMethodNames = changeAnalysis.getDeletedMethods().stream()
                .map(ChangeAnalysis.MethodSignature::getMethodName)
                .collect(Collectors.toSet());
        
        return fileImpact.getImpacts().stream()
                .allMatch(impact -> deletedMethodNames.contains(
                        impact.getAffectedMethod().getMethodName()));
    }
    
    /**
     * 确定影响类型
     */
    private TestImpactAnalysis.ImpactType determineImpactType(String content, int lineNumber) {
        String[] lines = content.split("\n");
        if (lineNumber <= 0 || lineNumber > lines.length) {
            return TestImpactAnalysis.ImpactType.DIRECT_INVOCATION;
        }
        
        String line = lines[lineNumber - 1];
        
        if (line.contains("Mockito.when") || line.contains("when(")) {
            return TestImpactAnalysis.ImpactType.MOCK_METHOD_CALL;
        } else if (line.contains("Assert") || line.contains("assertEquals") || 
                   line.contains("assertTrue") || line.contains("assertThat")) {
            return TestImpactAnalysis.ImpactType.ASSERTION_CALL;
        } else if (line.contains("@Before") || line.contains("@BeforeEach") || 
                   line.contains("setUp") || line.contains("init")) {
            return TestImpactAnalysis.ImpactType.SETUP_METHOD_CALL;
        }
        
        return TestImpactAnalysis.ImpactType.DIRECT_INVOCATION;
    }
    
    /**
     * 提取代码行
     */
    private String extractCodeLine(String content, int lineNumber) {
        String[] lines = content.split("\n");
        if (lineNumber > 0 && lineNumber <= lines.length) {
            return lines[lineNumber - 1].trim();
        }
        return "";
    }
    
    /**
     * 获取行号
     */
    private int getLineNumber(String content, int charIndex) {
        int lineNumber = 1;
        for (int i = 0; i < charIndex && i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                lineNumber++;
            }
        }
        return lineNumber;
    }
    
    /**
     * 查找包含指定行的方法名
     */
    private String findEnclosingMethod(String[] lines, int targetLine) {
        for (int i = targetLine - 1; i >= 0; i--) {
            String line = lines[i];
            if (line.contains("void ") || line.contains("public ") || 
                line.contains("private ") || line.contains("protected ")) {
                
                // 尝试提取方法名
                Pattern methodPattern = Pattern.compile("\\w+\\s+(\\w+)\\s*\\(");
                Matcher matcher = methodPattern.matcher(line);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        return "unknown";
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
     * 方法调用信息
     */
    private static class MethodCallInfo {
        private String methodName;
        private String enclosingMethod;
        private int lineNumber;
        
        public MethodCallInfo(String methodName, String enclosingMethod, int lineNumber) {
            this.methodName = methodName;
            this.enclosingMethod = enclosingMethod;
            this.lineNumber = lineNumber;
        }
        
        public String getMethodName() { return methodName; }
        public String getEnclosingMethod() { return enclosingMethod; }
        public int getLineNumber() { return lineNumber; }
    }
    
    /**
     * 方法调用收集器
     */
    private static class MethodCallCollector extends VoidVisitorAdapter<Void> {
        private final List<MethodCallInfo> methodCalls = new ArrayList<>();
        private String currentMethod = "unknown";
        
        @Override
        public void visit(MethodDeclaration method, Void arg) {
            String oldMethod = currentMethod;
            currentMethod = method.getNameAsString();
            super.visit(method, arg);
            currentMethod = oldMethod;
        }
        
        @Override
        public void visit(MethodCallExpr call, Void arg) {
            super.visit(call, arg);
            
            MethodCallInfo info = new MethodCallInfo(
                    call.getNameAsString(),
                    currentMethod,
                    call.getRange().map(range -> range.begin.line).orElse(0)
            );
            
            methodCalls.add(info);
        }
        
        public List<MethodCallInfo> getMethodCalls() {
            return methodCalls;
        }
    }
}
