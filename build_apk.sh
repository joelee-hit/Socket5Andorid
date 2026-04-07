#!/bin/bash
# 一键打包脚本：构建 Release APK

set -e # 遇到错误即退出

echo "==========================================="
echo "   Socket5Android 一键打包脚本 (Release)   "
echo "==========================================="

# 确保 gradlew 有执行权限
chmod +x ./gradlew

# 清理并开始打包
echo "[1/3] 正在清理项目..."
./gradlew clean --no-daemon

echo "[2/3] 正在编译 Release APK..."
./gradlew assembleRelease --no-daemon

echo "[3/3] 打包完成！"

# 查找生成的 apk 文件
APK_PATH=$(find app/build/outputs/apk/release -name "*.apk" | head -n 1)

if [ -n "$APK_PATH" ]; then
    echo "==========================================="
    echo "✅ 成功生成 APK:"
    echo "📂 路径: $APK_PATH"
    echo "==========================================="
else
    echo "❌ 警告: 未找到生成的 APK 文件，请检查构建日志。"
fi
