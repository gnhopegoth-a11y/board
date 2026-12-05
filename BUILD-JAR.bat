@echo off
setlocal
cd /d "%~dp0"
title UnstableBoard JAR builder
set "TOOLS=%~dp0tools"
if not exist "%TOOLS%" mkdir "%TOOLS%"

echo.
echo === Step 1/3: Java 21 ===
set "JAVA_HOME="
for /d %%d in ("%TOOLS%\jdk\jdk-*") do set "JAVA_HOME=%%~fd"
if not defined JAVA_HOME (
  echo Downloading Java 21, please wait...
  powershell -NoProfile -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest 'https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse' -OutFile '%TOOLS%\jdk.zip'"
  if errorlevel 1 goto fail
  powershell -NoProfile -Command "$ProgressPreference='SilentlyContinue'; Expand-Archive -Path '%TOOLS%\jdk.zip' -DestinationPath '%TOOLS%\jdk' -Force"
  if errorlevel 1 goto fail
  del "%TOOLS%\jdk.zip"
  for /d %%d in ("%TOOLS%\jdk\jdk-*") do set "JAVA_HOME=%%~fd"
)
if not exist "%JAVA_HOME%\bin\java.exe" goto fail

echo.
echo === Step 2/3: Maven ===
set "MVN=%TOOLS%\maven\apache-maven-3.9.9\bin\mvn.cmd"
if not exist "%MVN%" (
  echo Downloading Maven, please wait...
  powershell -NoProfile -Command "$ProgressPreference='SilentlyContinue'; Invoke-WebRequest 'https://archive.apache.org/dist/maven/maven-3/3.9.9/binaries/apache-maven-3.9.9-bin.zip' -OutFile '%TOOLS%\maven.zip'"
  if errorlevel 1 goto fail
  powershell -NoProfile -Command "$ProgressPreference='SilentlyContinue'; Expand-Archive -Path '%TOOLS%\maven.zip' -DestinationPath '%TOOLS%\maven' -Force"
  if errorlevel 1 goto fail
  del "%TOOLS%\maven.zip"
)
if not exist "%MVN%" goto fail

echo.
echo === Step 3/3: Building the plugin ===
call "%MVN%" -B package
if errorlevel 1 goto fail
if not exist "target\UnstableBoard.jar" goto fail

copy /y "target\UnstableBoard.jar" "%~dp0UnstableBoard.jar" >nul
echo.
echo ============================================================
echo  DONE!  UnstableBoard.jar is next to this file.
echo  Copy it into your server's plugins folder, then restart.
echo ============================================================
explorer /select,"%~dp0UnstableBoard.jar"
pause
exit /b 0

:fail
echo.
echo ============================================================
echo  Something went wrong. Scroll up and copy the red/error text
echo  and send it to Claude. Also check your internet connection.
echo ============================================================
pause
exit /b 1
