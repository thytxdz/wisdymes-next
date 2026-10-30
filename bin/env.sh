# 本项目的开发工具路径。由 bin/ 下的脚本自动加载，也可以手动 source。
# 只在当前命令里生效，不改全局配置，不影响旧系统使用的 Java 8 和 Node 14。
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
export JAVA_HOME="/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:/opt/homebrew/opt/node@24/bin:$ROOT/.tools/node_modules/.bin:$PATH"
