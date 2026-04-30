# TestHealer Agent 快速启动指南

## 5分钟快速开始

### 步骤 1: 构建项目

```bash
cd E:\Project\testHealerAgent
mvn clean package -DskipTests
```

### 步骤 2: 启动服务

```bash
java -jar target/test-healer-agent-1.0.0.jar
```

看到以下输出表示启动成功：
```
Started TestHealerApplication in X.XXX seconds
```

### 步骤 3: 验证服务

打开浏览器访问：http://localhost:8080/api/test-healer/health

应该看到：
```json
{
  "status": "UP",
  "service": "TestHealer Agent",
  "version": "1.0.0"
}
```

---

## 使用示例

### 场景 1: 修复最近的 commit

假设你在项目中做了一次重构，提交了一个 commit，现在测试失败了。

**Step 1: 获取 commit hash**
```bash
git log -1 --oneline
# 输出: abc1234 Refactor UserService to use email instead of phone
```

**Step 2: 调用 API 修复**
```bash
curl -X POST http://localhost:8080/api/test-healer/heal-commit \
  -H "Content-Type: application/json" \
  -d '{
    "repoPath": "E:/Project/your-project",
    "commitHash": "abc1234",
    "projectRootPath": "E:/Project/your-project"
  }'
```

**Step 3: 查看结果**
```json
{
  "success": true,
  "totalResults": 2,
  "successfulRepairs": 2,
  "failedRepairs": 0,
  "results": [
    {
      "success": true,
      "testFilePath": "E:/Project/your-project/src/test/java/UserServiceTest.java",
      "repairDescription": "应用了 3 处修复",
      "executionResult": {
        "passed": true,
        "totalTests": 15,
        "passedTests": 15
      }
    }
  ]
}
```

---

## 本地测试

### 创建测试项目

如果你想在不影响真实项目的情况下测试 TestHealer，可以创建一个简单的测试项目：

**Step 1: 创建测试目录**
```bash
mkdir test-project
cd test-project
git init
```

**Step 2: 创建示例类**

`src/main/java/UserService.java`:
```java
public class UserService {
    public String findByPhone(String phone) {
        return "User with phone: " + phone;
    }
}
```

**Step 3: 创建测试类**

`src/test/java/UserServiceTest.java`:
```java
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

public class UserServiceTest {
    
    @Test
    public void testFindByPhone() {
        UserService service = mock(UserService.class);
        when(service.findByPhone("123456")).thenReturn("User");
        
        String result = service.findByPhone("123456");
        assertEquals("User", result);
    }
}
```

**Step 4: 提交初始版本**
```bash
git add .
git commit -m "Initial commit"
```

**Step 5: 重构代码（模拟变更）**

修改 `UserService.java`:
```java
public class UserService {
    // 重命名方法
    public String findByEmail(String email) {
        return "User with email: " + email;
    }
}
```

**Step 6: 提交变更**
```bash
git add .
git commit -m "Refactor: change findByPhone to findByEmail"
```

**Step 7: 运行 TestHealer**

获取最新的 commit hash:
```bash
git log -1 --oneline
# 假设输出: def5678 Refactor: change findByPhone to findByEmail
```

调用 API:
```bash
curl -X POST http://localhost:8080/api/test-healer/heal-commit \
  -H "Content-Type: application/json" \
  -d '{
    "repoPath": "E:/Project/testHealerAgent/test-project",
    "commitHash": "def5678",
    "projectRootPath": "E:/Project/testHealerAgent/test-project"
  }'
```

TestHealer 会自动：
1. 分析方法变更（findByPhone → findByEmail）
2. 找到测试文件 UserServiceTest.java
3. 识别出 Mock 调用受影响
4. 自动替换 `when(service.findByPhone(...))` 为 `when(service.findByEmail(...))`
5. 运行测试验证修复

---

## Docker 部署（可选）

如果你想用 Docker 运行：

**Step 1: 创建 Dockerfile**

```dockerfile
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY . .
RUN mvn clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/target/test-healer-agent-1.0.0.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

**Step 2: 构建镜像**
```bash
docker build -t test-healer-agent .
```

**Step 3: 运行容器**
```bash
docker run -p 8080:8080 \
  -v /path/to/git/repo:/repo \
  test-healer-agent
```

---

## 常见问题排查

### Q1: 服务启动失败

**检查 JDK 版本**:
```bash
java -version
# 需要 Java 17+
```

**检查端口占用**:
```bash
netstat -ano | findstr :8080
```

如果端口被占用，修改 `application.yml`:
```yaml
server:
  port: 8081  # 改为其他端口
```

### Q2: Maven 构建失败

**清理缓存**:
```bash
mvn clean
rm -rf ~/.m2/repository/com/testhealer
mvn install
```

**跳过测试**:
```bash
mvn package -DskipTests
```

### Q3: API 返回错误

**查看详细日志**:
```bash
tail -f logs/test-healer.log
```

**常见错误**:
- `Invalid commit hash`: 检查 commit hash 是否正确
- `No test files found`: 确保测试文件命名规范（XxxTest.java）
- `Maven command failed`: 确保项目根目录有 pom.xml

### Q4: 修复后测试仍然失败

TestHealer 会自动回滚并生成人工干预建议。查看响应中的 `manualInterventionSuggestion` 字段。

---

## IDE 集成示例

### IntelliJ IDEA HTTP Client

在项目中创建 `test-healer.http` 文件：

```http
### 健康检查
GET http://localhost:8080/api/test-healer/health

### 修复 Commit
POST http://localhost:8080/api/test-healer/heal-commit
Content-Type: application/json

{
  "repoPath": "E:/Project/your-project",
  "commitHash": "abc123",
  "projectRootPath": "E:/Project/your-project"
}

### 修复工作区
POST http://localhost:8080/api/test-healer/heal-working-tree
Content-Type: application/json

{
  "repoPath": "E:/Project/your-project",
  "projectRootPath": "E:/Project/your-project"
}
```

---

## CI/CD 集成

### Jenkins Pipeline

```groovy
pipeline {
    agent any
    
    stages {
        stage('Build') {
            steps {
                sh 'mvn clean package -DskipTests'
            }
        }
        
        stage('Run Tests') {
            steps {
                sh 'mvn test'
            }
            post {
                failure {
                    script {
                        echo 'Tests failed, attempting auto-fix...'
                        
                        // 获取失败的 commit
                        def commitHash = sh(script: 'git rev-parse HEAD', returnStdout: true).trim()
                        
                        // 调用 TestHealer
                        sh """
                            curl -X POST http://test-healer:8080/api/test-healer/heal-commit \\
                                -H 'Content-Type: application/json' \\
                                -d '{
                                    "repoPath": "\${WORKSPACE}",
                                    "commitHash": "\${commitHash}",
                                    "projectRootPath": "\${WORKSPACE}"
                                }'
                        """
                        
                        // 重新运行测试
                        sh 'mvn test'
                    }
                }
            }
        }
    }
}
```

### GitLab CI

```yaml
test-with-healer:
  stage: test
  script:
    - mvn test || (
        echo "Tests failed, running TestHealer..." &&
        curl -X POST $TEST_HEALER_URL/heal-commit 
          -H 'Content-Type: application/json'
          -d "{\"repoPath\": \"$CI_PROJECT_DIR\", \"commitHash\": \"$CI_COMMIT_SHA\"}" &&
        mvn test
      )
  retry: 1
```

---

## 下一步

- 📖 阅读 [ARCHITECTURE.md](ARCHITECTURE.md) 了解系统设计
- 🔧 查看 [examples/usage-example.sh](examples/usage-example.sh) 更多使用示例
- 🐛 遇到问题？查看 [README.md](README.md) 的常见问题部分
- 🚀 想贡献代码？欢迎提交 Pull Request！

---

**祝你使用愉快！** 🎉
