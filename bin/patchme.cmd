@echo off
setlocal
rem In a release the JAR is next to this file, and in the project it is where Maven builds it.
set "JAR=%~dp0patchme.jar"
if not exist "%JAR%" set "JAR=%~dp0..\cli\target\patchme.jar"
if not exist "%JAR%" goto missing
java -Xmx3g -jar "%JAR%" %*
exit /b %ERRORLEVEL%

:missing
echo patchme.jar is missing. Keep it next to this file, or run "mvnw package" in the project folder. 1>&2
exit /b 1
