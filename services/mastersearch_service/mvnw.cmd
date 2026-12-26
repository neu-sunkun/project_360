@ECHO OFF
SETLOCAL
SET "PROJECT_DIR=%~dp0"
SET "PROJECT_DIR=%PROJECT_DIR:~0,-1%"
SET "WRAPPER_JAR=%PROJECT_DIR%\.mvn\wrapper\maven-wrapper.jar"
IF NOT EXIST "%WRAPPER_JAR%" (
  ECHO Maven Wrapper JAR is missing: %WRAPPER_JAR%
  ECHO Restore .mvn\wrapper\maven-wrapper.jar before building.
  EXIT /B 1
)
IF DEFINED JAVA_HOME (
  SET "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) ELSE (
  SET "JAVA_EXE=java.exe"
)
"%JAVA_EXE%" "-Dmaven.multiModuleProjectDirectory=%PROJECT_DIR%" "-Dmaven.user.home=%PROJECT_DIR%\.mvn-cache" "-Dmaven.repo.local=%PROJECT_DIR%\.mvn-cache\repository" -classpath "%WRAPPER_JAR%" org.apache.maven.wrapper.MavenWrapperMain %*
SET "MAVEN_EXIT_CODE=%ERRORLEVEL%"
ENDLOCAL & EXIT /B %MAVEN_EXIT_CODE%
