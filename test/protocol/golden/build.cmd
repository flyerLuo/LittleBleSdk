@echo off
rem Build and run the C-side Golden Test (nanopb).
rem Requires a C compiler (w64devkit gcc / LLVM clang / gcc / zig cc).

setlocal
set GOLDEN=%~dp0
set NPB=%~dp0..\..\..\device\common\third_party\nanopb
set GEN=%~dp0generated
set VEC=%~dp0..\..\..\protocol\test-vectors\hello_envelope.bin
set CC=

rem 1) explicit override via CC_EXE env var
if not "%CC_EXE%"=="" set "CC=%CC_EXE%"

rem 2) known compiler locations
if "%CC%"=="" if exist "%TEMP%\opencode\w64devkit\out\w64devkit\bin\gcc.exe" set "CC=%TEMP%\opencode\w64devkit\out\w64devkit\bin\gcc.exe"
if "%CC%"=="" if exist "C:\Program Files\LLVM\bin\clang.exe" set "CC=C:\Program Files\LLVM\bin\clang.exe"

rem 3) PATH lookup
if "%CC%"=="" where gcc >nul 2>nul && set "CC=gcc"
if "%CC%"=="" where clang >nul 2>nul && set "CC=clang"
if "%CC%"=="" where zig >nul 2>nul && set "CC=zig cc"

if "%CC%"=="" (
  echo No C compiler found. Install w64devkit / LLVM / gcc / clang / zig and retry.
  exit /b 1
)

echo Using compiler: %CC%

if "%CC%"=="zig cc" (
  zig cc -I"%NPB%" -I"%GEN%" "%GOLDEN%golden_test.c" "%NPB%\pb_common.c" "%NPB%\pb_decode.c" "%GEN%\common.pb.c" "%GEN%\command.pb.c" -o "%GOLDEN%golden_test.exe"
) else (
  "%CC%" -std=c99 -Wall -I"%NPB%" -I"%GEN%" "%GOLDEN%golden_test.c" "%NPB%\pb_common.c" "%NPB%\pb_decode.c" "%GEN%\common.pb.c" "%GEN%\command.pb.c" -o "%GOLDEN%golden_test.exe"
)

if errorlevel 1 exit /b 1

"%GOLDEN%golden_test.exe" "%VEC%"
exit /b %errorlevel%
