@rem Gradle startup script for Windows
@rem Gradle state lives under C:\apk-builds\BuildFiles.
@if "%DEBUG%"=="" @echo off
setlocal
set DIRNAME=%~dp0
if "%DIRNAME%"=="" set DIRNAME=.
set APP_HOME=%DIRNAME%
set CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar
set GRADLE_USER_HOME=C:\apk-builds\BuildFiles\gradle-home
set APK_BUILDS_DIR=C:\apk-builds\BuildFiles

java -Xmx64m -Xms64m -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*

endlocal
