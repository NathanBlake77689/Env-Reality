@echo off
setlocal
where mvn >nul 2>nul
if errorlevel 1 (
  echo Maven was not found. Install Apache Maven 3.9+ and add its bin folder to PATH.
  exit /b 1
)
where java >nul 2>nul
if errorlevel 1 (
  echo Java was not found. Install JDK 21 and add it to PATH.
  exit /b 1
)
echo Building Env Reality 1.7.0...
mvn clean package
if errorlevel 1 exit /b %errorlevel%
echo.
echo Build complete: target\env-reality-1.7.0.jar
endlocal
