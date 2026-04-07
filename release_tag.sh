#!/bin/bash
# 一键推送并打 Tag 脚本，触发 GitHub Actions 自动构建 Release

set -e

if [ -z "$1" ]; then
    echo "❌ 错误：请提供版本号！"
    echo "💡 用法：./release_tag.sh v1.0.0"
    exit 1
fi

VERSION=$1

# 检查版本号是否以 v 开头并符合 v*.*.* 格式 (GitHub Actions 配置为此格式才会触发)
if [[ ! "$VERSION" =~ ^v[0-9]+\.[0-9]+\.[0-9]+.*$ ]]; then
    echo "⚠️ 警告：建议版本号格式为 v*.*.* (例如 v1.0.0)，否则可能无法触发 GitHub Actions 的 Release 流程！"
    read -p "是否继续？(y/n) " -n 1 -r
    echo
    if [[ ! $REPLY =~ ^[Yy]$ ]]; then
        echo "已取消。"
        exit 1
    fi
fi

echo "==========================================="
echo "   🚀 准备发布版本: $VERSION"
echo "==========================================="

# 获取当前分支名
CURRENT_BRANCH=$(git rev-parse --abbrev-ref HEAD)

# 推送当前分支的所有本地提交
echo "[1/3] 推送本地分支 ($CURRENT_BRANCH) 提交到远程仓库..."
git push origin "$CURRENT_BRANCH"

# 创建 Tag
echo "[2/3] 创建本地 Tag: $VERSION..."
# 如果 tag 已存在，先删除本地和远程的 tag
if git rev-parse "$VERSION" >/dev/null 2>&1; then
    echo "⚠️ Tag $VERSION 已存在，正在覆盖..."
    git tag -d "$VERSION"
    git push origin :refs/tags/"$VERSION" || true
fi
git tag "$VERSION"

# 推送 Tag
echo "[3/3] 推送 Tag 到远程仓库..."
git push origin "$VERSION"

echo "==========================================="
echo "✅ 成功推送并发布 Tag: $VERSION！"
echo "⏳ GitHub Actions 应该已开始自动构建并发布 Release。"
echo "🔗 请前往 GitHub 仓库的 Actions 页面查看进度。"
echo "==========================================="
