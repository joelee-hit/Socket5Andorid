#!/bin/bash
# 一键打包脚本：构建 Release APK

set -e # 遇到错误即退出

echo "==========================================="
echo "   Socket5Android 一键打包脚本 (Release)   "
echo "==========================================="

# 检查并设置 JAVA_HOME (针对 Mac 上原环境变量无效的情况)
if [ ! -d "$JAVA_HOME" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
    if [ -x "/usr/libexec/java_home" ]; then
        # 尝试优先查找 JDK 17-21 之间的版本，找不到就用默认
        export JAVA_HOME=$(/usr/libexec/java_home -v 19 2>/dev/null || /usr/libexec/java_home)
        echo "🔄 已自动修正并设置 JAVA_HOME: $JAVA_HOME"
    fi
fi

# 检查并设置 ANDROID_HOME (针对未配置环境变量的情况)
if [ -z "$ANDROID_HOME" ]; then
    if [ -d "$HOME/Library/Android/sdk" ]; then
        export ANDROID_HOME="$HOME/Library/Android/sdk"
        echo "🔄 已自动修正并设置 ANDROID_HOME: $ANDROID_HOME"
    fi
fi

# 确保 gradlew 有执行权限
chmod +x ./gradlew

# 清理并开始打包
echo "[1/3] 正在清理项目..."
./gradlew clean --no-daemon

echo "[2/3] 正在编译 Release APK..."
./gradlew assembleRelease -x lintVitalRelease -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lint --no-daemon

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
