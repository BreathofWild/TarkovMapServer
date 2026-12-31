@echo off
setlocal
cd /d "%~dp0"

if exist ".toolchain\jdk\jdk-21.0.13.1+2\bin\java.exe" (
  set "JAVA_EXE=.toolchain\jdk\jdk-21.0.13.1+2\bin\java.exe"
) else (
  set "JAVA_EXE=java"
)

rem 低内存配置: 堆上限 128MB，串行GC，按需调整
"%JAVA_EXE%" -Xms32m -Xmx128m -XX:+UseSerialGC -XX:MaxMetaspaceSize=96m ^
  -Dfile.encoding=UTF-8 -jar "target\tarkov-map-server.jar" %*
