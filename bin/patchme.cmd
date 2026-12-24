@echo off
setlocal
set "JAR=%~dp0..\cli\target\patchme.jar"
if not exist "%JAR%" goto missing
java -jar "%JAR%" %*
exit /b %ERRORLEVEL%

:missing
echo patchme is not built yet. Run "mvnw package" in the project folder first. 1>&2
exit /b 1
