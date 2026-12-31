@echo off
setlocal
cd /d "%~dp0"

rem 用法:
rem   start.bat                          连接 config.json / 默认本机 8080
rem   start.bat http://192.168.1.5:8080  写入服务器地址后启动（局域网访问服务端）
if not "%~1"=="" (
  >config.json echo {"server": "%~1"}
  echo [overlay] 服务器地址已写入 config.json: %~1
)

rem 优先使用仓库自带的便携 Node（.toolchain\node），否则用系统 Node
set "PORTABLE_NODE=%~dp0..\.toolchain\node"
if exist "%PORTABLE_NODE%\node.exe" (
  set "PATH=%PORTABLE_NODE%;%PATH%"
)
where node >nul 2>nul
if errorlevel 1 (
  echo [overlay] 未找到 Node.js。请安装 Node 18+，或保持 .toolchain\node 目录存在。
  pause
  exit /b 1
)

if not exist "node_modules\electron" (
  echo [overlay] 首次运行，安装 Electron 依赖（约 100MB，仅一次）...
  call npm install --no-audit --no-fund
  if errorlevel 1 (
    echo [overlay] 依赖安装失败，请检查网络后重试
    pause
    exit /b 1
  )
)

call npx electron .
