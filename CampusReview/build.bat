@echo off
rem ============================================================
rem  CampusReview - build script (Windows 11)
rem  Compiles src\com\campusreview\*.java into webapp\WEB-INF\classes
rem  Needs: JDK 17+ (javac) and Apache Tomcat 10.1 (CATALINA_HOME)
rem ============================================================
setlocal
cd /d "%~dp0"

where javac >nul 2>nul
if errorlevel 1 (
  echo [ERROR] javac not found. Install JDK 17 or newer and add it to PATH.
  exit /b 1
)
if "%CATALINA_HOME%"=="" (
  echo [ERROR] CATALINA_HOME is not set. Set it to your Tomcat 10.1 folder, for example:
  echo         setx CATALINA_HOME "C:\apache-tomcat-10.1.34"
  echo         ^(then open a new Command Prompt^)
  exit /b 1
)
if not exist "%CATALINA_HOME%\lib\servlet-api.jar" (
  echo [ERROR] "%CATALINA_HOME%\lib\servlet-api.jar" not found. Is CATALINA_HOME a Tomcat 10.1 folder?
  exit /b 1
)
where sqlite3 >nul 2>nul
if errorlevel 1 (
  echo [WARNING] sqlite3.exe was not found on PATH. The build works, but the application needs it to run.
)

echo Checking required files...
for %%F in (database\schema.sql database\seed.sql webapp\index.html webapp\login.html webapp\register.html webapp\forgot.html webapp\head.html webapp\student.html webapp\review.html webapp\error.html webapp\api\auth.jsp webapp\api\head.jsp webapp\api\student.jsp webapp\WEB-INF\web.xml webapp\css\style.css webapp\js\common.js webapp\js\dashboard.js webapp\js\auth.js webapp\js\head.js webapp\js\student.js webapp\js\review.js src\com\campusreview\Database.java) do (
  if not exist "%%F" (
    echo [ERROR] Missing file: %%F
    exit /b 1
  )
)

if exist "webapp\WEB-INF\classes" rmdir /s /q "webapp\WEB-INF\classes"
mkdir "webapp\WEB-INF\classes"

echo Compiling...
javac -encoding UTF-8 --release 17 -Xlint:all -cp "%CATALINA_HOME%\lib\servlet-api.jar;%CATALINA_HOME%\lib\jsp-api.jar" -d "webapp\WEB-INF\classes" src\com\campusreview\*.java
if errorlevel 1 (
  echo [ERROR] Compilation failed.
  exit /b 1
)

if not exist "data\outbox" mkdir "data\outbox"
if not exist "database" mkdir "database"
echo.
echo Build finished. Now run run.bat
exit /b 0
