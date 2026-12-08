@echo off
cd /d "%~dp0"
call "D:\anzhuang\apache-maven-3.9.16\bin\mvn.cmd" -B -DskipTests package
