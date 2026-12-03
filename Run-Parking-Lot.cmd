@echo off
setlocal
pushd "%~dp0" || exit /b 1
set "PARKING_JAVA="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "PARKING_JAVA=%JAVA_HOME%\bin\java.exe"
if not defined PARKING_JAVA for %%J in (java.exe) do set "PARKING_JAVA=%%~$PATH:J"
if not defined PARKING_JAVA (
    for /d %%E in ("%USERPROFILE%\.vscode\extensions\redhat.java-*") do (
        for /d %%R in ("%%~fE\jre\*") do (
            if exist "%%~fR\bin\java.exe" set "PARKING_JAVA=%%~fR\bin\java.exe"
        )
    )
)
if not defined PARKING_JAVA (
    echo Java 11 or newer is required. Install a JDK and set JAVA_HOME to its folder.
    goto :failed
)
if not exist "dist\ParkingLotSystem.jar" (
    echo Build the project in NetBeans to create dist\ParkingLotSystem.jar.
    goto :failed
)
"%PARKING_JAVA%" -jar "dist\ParkingLotSystem.jar"
if errorlevel 1 goto :failed
popd
exit /b 0

:failed
pause
popd
exit /b 1
