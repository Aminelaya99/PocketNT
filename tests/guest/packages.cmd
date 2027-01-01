@echo off
rem Packages of apps are opened by our shell: Windows' own way needs the app platform.
for %%e in (.msix .appx .msixbundle .appxbundle) do assoc %%e
ftype PocketNT.Package
