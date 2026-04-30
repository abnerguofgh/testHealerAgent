# TestHealer Agent 架构设计

## 系统架构图

```
┌─────────────────────────────────────────────────────────────┐
│                      REST API Layer                         │
│              TestHealerController (Spring MVC)              │
│                                                             │
│  POST /heal-commit    POST /heal-working-tree               │
│  GET  /health         GET  /info                            │
└────────────────────┬────────────────────────────────────────┘
                     │
                     ▼
┌─────────────────────────────────────────────────────────────┐
│                    Service Layer                            │
│                TestHealerService                            │
│                                                             │
│  协调完整的修复流程:                                         │
│  Git分析 → 变更分析 → 影响推理 → 修复 → 验证               │
└──┬──────────────┬──────────────┬──────────────┬────────────┘
   │              │              │              │
   ▼              ▼              ▼              ▼
┌────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐
│  Git   │  │ Change   │  │ Impact   │  │  Test    │
│ Diff   │→ │ Analyzer │→ │Reasoning │→ │ Repairer │
│Analyzer│  │          │  │ Engine   │  │          │
└────────┘  └──────────┘  └──────────┘  └────┬─────┘
                                              │
                                              ▼
                                       ┌──────────┐
                                       │  Test    │
                                       │Validator │
                                       └──────────┘
```

## 核心组件说明

### 1. GitDiffAnalyzer (Git Diff 分析器)

**职责**: 
- 解析 Git commit 变更
- 提取 Java 文件级别的变更
- 支持工作区变更分析

**技术**:
- JGit library
- DiffEntry 分析
- Tree Parser

**输入**: repoPath, commitHash  
**输出**: List<ChangeAnalysis>

---

### 2. ChangeAnalyzer (变更分析器)

**职责**:
- AST 级别的方法签名分析
- 识别删除/重命名/新增/修改的方法
- 计算相似度评分

**技术**:
- JavaParser
- AST Visitor Pattern
- Levenshtein Distance 算法

**输入**: oldFilePath, newFilePath  
**输出**: ChangeAnalysis (包含方法级别的变更详情)

**关键算法**:
```java
// 方法重命名检测
for (deletedMethod : deletedMethods) {
    for (addedMethod : addedMethods) {
        score = calculateSimilarity(deletedMethod, addedMethod);
        if (score > 0.6) {
            markAsRenamed(deletedMethod, addedMethod, score);
        }
    }
}
```

---

### 3. ImpactReasoningEngine (影响面推理引擎)

**职责**:
- Chain-of-Thought 推理链
- 定位受影响的测试文件
- 分析 Mock/断言/Setup 中的影响
- 生成修复策略建议

**技术**:
- JavaParser AST 遍历
- 正则表达式模式匹配
- 规则引擎

**推理流程**:
```
Step 1: 找到测试文件 (XxxTest.java)
   ↓
Step 2: 收集所有方法调用
   ↓
Step 3: 匹配变更的方法
   ↓
Step 4: 确定影响类型 (MOCK/ASSERTION/SETUP/DIRECT)
   ↓
Step 5: 生成修复策略 (REPLACE_MOCK/UPDATE_ASSERTION/REMOVE_TEST/MANUAL_REVIEW)
```

**影响类型**:
- `MOCK_METHOD_CALL`: Mockito.when() 中的方法调用
- `ASSERTION_CALL`: Assert 语句中的方法调用
- `SETUP_METHOD_CALL`: @Before/@BeforeEach 中的调用
- `DIRECT_INVOCATION`: 直接方法调用

**修复策略**:
- `REPLACE_MOCK`: 替换 Mock 路径
- `UPDATE_ASSERTION`: 更新断言逻辑
- `REMOVE_TEST`: 标记为废弃测试
- `MANUAL_REVIEW`: 需要人工审查

---

### 4. TestRepairer (测试修复器)

**职责**:
- 执行代码修复
- 创建文件备份
- 应用代码变更

**修复策略实现**:

#### REPLACE_MOCK
```java
// 原代码
when(userService.findByPhone("123")).thenReturn(user);

// 修复后
when(userService.findByEmail("123")).thenReturn(user);
```

#### UPDATE_ASSERTION
```java
// 原代码
assertEquals(expected, service.findByPhone(phone));

// 修复后（需调整参数）
assertEquals(expected, service.findByEmail(email));
```

#### REMOVE_TEST
```java
// 添加废弃标记
@Deprecated
@Test
public void testOldMethod() { ... }
```

**安全机制**:
- 修复前自动备份: `file.java.backup.{timestamp}`
- 记录所有代码变更: List<CodeChange>
- 支持回滚操作

---

### 5. TestValidator (测试验证器)

**职责**:
- 执行 Maven/Gradle 测试
- 验证修复结果
- 重试机制（最多 2 次）
- 失败时自动回滚

**验证流程**:
```
Step 1: 执行测试 (mvn test -Dtest=XxxTest)
   ↓
Step 2: 解析测试结果
   ↓
Step 3: 判断是否通过
   ├─ 通过 → 返回成功
   └─ 失败 → 重试次数 < 2?
       ├─ 是 → 再次修复 + 验证
       └─ 否 → 回滚 + 生成人工干预建议
```

**超时控制**: 60 秒

**回滚机制**:
```java
if (retryCount >= MAX_RETRY_COUNT) {
    restoreBackup(backupPath, originalPath);
    generateManualInterventionSuggestion();
}
```

---

## 数据流图

```
Git Commit
    │
    ▼
┌──────────────┐
│ GitDiff      │ ChangeAnalysis
│ Analyzer     │──────────┐
└──────────────┘          │
                          ▼
                  ┌──────────────┐
                  │   Impact     │ TestImpactAnalysis
                  │  Reasoning   │──────────┐
                  └──────────────┘          │
                                            ▼
                                    ┌──────────────┐
                                    │ TestRepairer │ RepairResult
                                    └──────────────┘────────┐
                                                             │
                                                             ▼
                                                     ┌──────────────┐
                                                     │ TestValidator│
                                                     └──────────────┘
                                                             │
                                                ┌────────────┴────────────┐
                                                │                         │
                                           成功 ✓                     失败 ✗
                                                │                         │
                                                │                   回滚 + 建议
                                                │                         │
                                                └────────────┬────────────┘
                                                             ▼
                                                      返回最终结果
```

---

## 设计模式

### 1. 策略模式 (Strategy Pattern)
用于选择不同的修复策略：
```java
switch (impact.getSuggestedStrategy()) {
    case REPLACE_MOCK:
        replaceMockCalls();
        break;
    case UPDATE_ASSERTION:
        updateAssertions();
        break;
    case REMOVE_TEST:
        removeObsoleteTests();
        break;
}
```

### 2. 访问者模式 (Visitor Pattern)
用于 AST 遍历：
```java
class MethodCollector extends VoidVisitorAdapter<Void> {
    @Override
    public void visit(MethodDeclaration method, Void arg) {
        // 收集方法信息
    }
}
```

### 3. 模板方法模式 (Template Method)
验证流程的固定步骤：
```java
public RepairResult validateRepair(RepairResult result) {
    backup();
    repair();
    executeTests();
    if (failed && retry < MAX) {
        retry();
    } else if (failed) {
        rollback();
    }
    return result;
}
```

---

## 性能优化

### 1. 并行处理
未来可以并行处理多个测试文件：
```java
changeAnalyses.parallelStream()
    .map(this::processChange)
    .collect(Collectors.toList());
```

### 2. 缓存机制
- 缓存已解析的 AST 树
- 缓存测试结果（相同文件不重复执行）

### 3. 增量分析
只分析变更的文件，而非整个项目

---

## 扩展点

### 1. 集成 AI (GPT-4)
在 `TestValidator` 的重试逻辑中：
```java
if (retryCount > 0) {
    String aiPrompt = buildPrompt(failureMessages, code);
    String aiFix = callGPT4(aiPrompt);
    applyAIFix(aiFix);
}
```

### 2. 支持更多构建工具
扩展 `TestValidator.buildMavenTestCommand()`:
```java
if (isGradleProject()) {
    return "gradle test --tests " + testClass;
} else if (isBazelProject()) {
    return "bazel test //" + testClass;
}
```

### 3. IDE 插件集成
提供 Eclipse/IntelliJ 插件，直接调用 REST API

---

## 监控与日志

### 关键指标
- 修复成功率
- 平均修复时间
- Token 消耗量
- 回滚率

### 日志级别
- `INFO`: 修复流程关键步骤
- `DEBUG`: 详细的变更分析
- `WARN`: 测试失败、需要人工干预
- `ERROR`: 系统异常

---

## 安全性

### 1. 文件操作安全
- 所有修改都有备份
- 限制文件访问范围（项目目录内）
- 防止路径遍历攻击

### 2. 命令注入防护
- 白名单验证测试类名
- 使用 ProcessBuilder 而非 Runtime.exec()
- 转义特殊字符

### 3. 资源限制
- 测试执行超时（60秒）
- 最大重试次数（2次）
- 文件大小限制

---

## 未来演进

### Phase 1 (当前)
✓ 基础的 Git 分析  
✓ AST 变更检测  
✓ 规则-based 修复  

### Phase 2 (下一步)
○ 集成 GPT-4 智能修复  
○ 支持更多测试框架 (TestNG, Spock)  
○ IDE 插件开发  

### Phase 3 (长期)
○ 预测性测试维护（在重构前给出建议）  
○ 测试覆盖率分析  
○ 团队协作功能（共享修复经验）  
