@echo off
:: Copyright (c) 2019 The Chromium Embedded Framework Authors. All rights
:: reserved. Use of this source code is governed by a BSD-style license
:: that can be found in the LICENSE file.

set RETURNCODE=
setlocal DisableDelayedExpansion
set TEST_RESULT=1

cd ..

if "%1" == "" (
echo ERROR: Please specify a target platform: win32, win64 or winarm64
goto end
)

if "%2" == "" (
echo ERROR: Please specify a build type: Debug or Release
goto end
)

if "%JAVA_HOME%" == "" (
echo ERROR: Please set the JAVA_HOME environment variable
goto end
)

set OUT_PATH=.\out\%~1

set LIB_PATH=.\jcef_build\native\%~2
if not exist %LIB_PATH% (
echo ERROR: Native build output path does not exist
goto end
)

:: The JUnit console launcher's -cp option does not expand a trailing "\*"
:: wildcard the way the java launcher does, so list the jogamp jars
:: explicitly. They are needed by tests that create OSR browsers.
setlocal EnableDelayedExpansion
set CLS_PATH=%OUT_PATH%
for %%f in (.\third_party\jogamp\jar\*.jar) do set CLS_PATH=%%f;!CLS_PATH!
endlocal & set "CLS_PATH=%CLS_PATH%"

:: Remove the first two params (%1 and %2) and pass the rest to java.
set RESTVAR=
set REPORTS_DIR=
shift
shift
:loop1
if "%~1"=="" goto after_loop
set "ARG=%~1"
set "ARG=%ARG:"=%"
set "NEXT_ARG=%~2"
if /i "%ARG:~0,14%"=="--reports-dir=" (
if "%ARG:~14%"=="" goto missing_reports_dir
set "REPORTS_DIR=%ARG:~14%"
shift
goto loop1
)
if /i "%ARG%"=="--reports-dir" (
if "%NEXT_ARG%"=="" goto missing_reports_dir
if "%NEXT_ARG:~0,2%"=="--" goto missing_reports_dir
set "REPORTS_DIR=%NEXT_ARG%"
shift
shift
goto loop1
)
set RESTVAR=%RESTVAR% %1
shift
goto loop1
:after_loop

:: JUnit can fail to load JVM DLLs if you don't explicitly set the PATH.
set PATH="%JAVA_HOME%\bin"

:: JOGL needs access to AWT internals on modular JDKs (Java 9+).
set JVM_ARGS=
java --list-modules >nul 2>&1
if not errorlevel 1 set JVM_ARGS=--add-exports=java.desktop/sun.awt=ALL-UNNAMED

:: Windowed input needs the windowed CEF configuration. CEF cannot be
:: reinitialized in one JVM, so isolate these tests from the OSR-enabled suite.
:: Disable expansion so the negated JUnit tag expression keeps its literal !.
setlocal DisableDelayedExpansion
set OSR_REPORT_ARGS=
set WINDOWED_REPORT_ARGS=
if defined REPORTS_DIR set OSR_REPORT_ARGS=--reports-dir="%REPORTS_DIR%\osr"
if defined REPORTS_DIR set WINDOWED_REPORT_ARGS=--reports-dir="%REPORTS_DIR%\windowed"
java %JVM_ARGS% -Djava.library.path=%LIB_PATH% -jar .\third_party\junit\junit-platform-console-standalone-1.4.2.jar -cp "%CLS_PATH%" --disable-ansi-colors --select-package tests.junittests --exclude-tag=windowed-input %OSR_REPORT_ARGS% %RESTVAR%
set OSR_RESULT=%ERRORLEVEL%
java %JVM_ARGS% -Djava.library.path=%LIB_PATH% -jar .\third_party\junit\junit-platform-console-standalone-1.4.2.jar -cp "%CLS_PATH%" --disable-ansi-colors --select-package tests.junittests --exclude-tag=!windowed-input %WINDOWED_REPORT_ARGS% %RESTVAR%
set WINDOWED_RESULT=%ERRORLEVEL%
:: JUnit returns 2 for --fail-if-no-tests. One phase may legitimately be empty
:: after user filtering; fail for no tests only when both phases are empty.
set TEST_RESULT=0
if "%OSR_RESULT%"=="2" if "%WINDOWED_RESULT%"=="2" set TEST_RESULT=2
if not "%OSR_RESULT%"=="0" if not "%OSR_RESULT%"=="2" set TEST_RESULT=%OSR_RESULT%
if not "%WINDOWED_RESULT%"=="0" if not "%WINDOWED_RESULT%"=="2" set TEST_RESULT=%WINDOWED_RESULT%
endlocal & set TEST_RESULT=%TEST_RESULT%
goto end

:missing_reports_dir
echo ERROR: --reports-dir requires a nonempty directory path

:end
endlocal & set RETURNCODE=%TEST_RESULT% & exit /B %TEST_RESULT%
