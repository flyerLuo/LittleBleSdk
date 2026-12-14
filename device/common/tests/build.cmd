@echo off
setlocal
set "COMPILER=%CC_EXE%"
set "BUILD_DIR=%~dp0..\build\host-tests"

if not defined COMPILER for /f "delims=" %%F in ('where gcc 2^>nul') do if not defined COMPILER set "COMPILER=%%F"
if not defined COMPILER for /f "delims=" %%F in ('where clang 2^>nul') do if not defined COMPILER set "COMPILER=%%F"
if not defined COMPILER for /f "delims=" %%F in ('where zig 2^>nul') do if not defined COMPILER set "COMPILER=%%F"
if defined COMPILER set "COMPILER=%COMPILER:\=/%"

if not defined COMPILER (
  cmake -S "%~dp0.." -B "%BUILD_DIR%"
) else (
  if /i "%COMPILER:~-7%"=="zig.exe" (
    cmake -S "%~dp0.." -B "%BUILD_DIR%" -G Ninja "-DCMAKE_C_COMPILER=%COMPILER%" -DCMAKE_C_COMPILER_ARG1=cc
  ) else (
    cmake -S "%~dp0.." -B "%BUILD_DIR%" -G Ninja "-DCMAKE_C_COMPILER=%COMPILER%"
  )
)
if errorlevel 1 exit /b 1
cmake --build "%BUILD_DIR%" --config Debug
if errorlevel 1 exit /b 1
ctest --test-dir "%BUILD_DIR%" -C Debug --output-on-failure
exit /b %errorlevel%
