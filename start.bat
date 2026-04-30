@echo off
echo Starting TestHealer Agent...
java --add-opens jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED ^
     --add-opens jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED ^
     --add-opens jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED ^
     --add-opens jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED ^
     -jar target/test-healer-agent-1.0.0.jar
pause
