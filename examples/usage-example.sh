#!/bin/bash

# TestHealer Agent 使用示例脚本

echo "=========================================="
echo "TestHealer Agent - 使用示例"
echo "=========================================="
echo ""

# 配置
API_BASE_URL="http://localhost:8080/api/test-healer"
REPO_PATH="/path/to/your/git/repo"
PROJECT_PATH="/path/to/your/project"
COMMIT_HASH="abc123def456"

echo "1. 检查服务状态..."
curl -X GET "${API_BASE_URL}/health" | jq .
echo ""
echo ""

echo "2. 获取服务信息..."
curl -X GET "${API_BASE_URL}/info" | jq .
echo ""
echo ""

echo "3. 修复指定 commit 的测试断裂..."
curl -X POST "${API_BASE_URL}/heal-commit" \
  -H "Content-Type: application/json" \
  -d "{
    \"repoPath\": \"${REPO_PATH}\",
    \"commitHash\": \"${COMMIT_HASH}\",
    \"projectRootPath\": \"${PROJECT_PATH}\"
  }" | jq .
echo ""
echo ""

echo "4. 修复工作区变更..."
curl -X POST "${API_BASE_URL}/heal-working-tree" \
  -H "Content-Type: application/json" \
  -d "{
    \"repoPath\": \"${REPO_PATH}\",
    \"projectRootPath\": \"${PROJECT_PATH}\"
  }" | jq .
echo ""
echo ""

echo "=========================================="
echo "完成！"
echo "=========================================="
