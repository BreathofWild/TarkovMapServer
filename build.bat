@echo off
setlocal
cd /d "%~dp0"
set "JAVA_HOME=%~dp0.toolchain\jdk\jdk-21.0.13.1+2"
set "PATH=%JAVA_HOME%\bin;%PATH%"
".toolchain\maven\apache-maven-3.9.9\bin\mvn.cmd" -s ".toolchain\settings.xml" -DskipTests package
if errorlevel 1 exit /b 1
echo.
echo Build OK: target\tarkov-map-server.jar
