@echo off
rem ============================================================
rem  CampusReview - start script (Windows 11)
rem  Starts Tomcat 10.1 with this project as the root web application.
rem  Open http://localhost:8080 in your browser. Stop with Ctrl+C.
rem ============================================================
setlocal
cd /d "%~dp0"

if "%CATALINA_HOME%"=="" (
  echo [ERROR] CATALINA_HOME is not set. See README.md, section "Installation".
  exit /b 1
)
if not exist "%CATALINA_HOME%\bin\catalina.bat" (
  echo [ERROR] "%CATALINA_HOME%\bin\catalina.bat" not found.
  exit /b 1
)
where sqlite3 >nul 2>nul
if errorlevel 1 (
  echo [ERROR] sqlite3.exe not found on PATH. Install "sqlite-tools" from https://sqlite.org/download.html
  echo         and add its folder to PATH ^(or set SQLITE3_PATH in .env^).
  exit /b 1
)
if not exist ".env" (
  echo [ERROR] No .env file. Copy .env.example to .env and fill in the values ^(see README.md^).
  exit /b 1
)
if not exist "webapp\WEB-INF\classes\com\campusreview\Database.class" (
  echo Classes not built yet - running build.bat first...
  call build.bat
  if errorlevel 1 exit /b 1
)

rem --- prepare the Tomcat instance folder (CATALINA_BASE) ---
if not exist "tomcat\logs" mkdir "tomcat\logs"
if not exist "tomcat\temp" mkdir "tomcat\temp"
if not exist "tomcat\work" mkdir "tomcat\work"
if not exist "tomcat\webapps" mkdir "tomcat\webapps"
copy /y "%CATALINA_HOME%\conf\web.xml" "tomcat\conf\web.xml" >nul
copy /y "%CATALINA_HOME%\conf\catalina.properties" "tomcat\conf\catalina.properties" >nul
if exist "%CATALINA_HOME%\conf\logging.properties" copy /y "%CATALINA_HOME%\conf\logging.properties" "tomcat\conf\logging.properties" >nul

if "%CAMPUS_PORT%"=="" set CAMPUS_PORT=8080
set "CATALINA_BASE=%~dp0tomcat"
set "JAVA_OPTS=-Dfile.encoding=UTF-8 -Dcampus.port=%CAMPUS_PORT%"

echo Starting CampusReview on http://localhost:%CAMPUS_PORT% ...
call "%CATALINA_HOME%\bin\catalina.bat" run
