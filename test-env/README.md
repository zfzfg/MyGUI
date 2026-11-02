# Test environment

A throwaway Purpur server and Fabric client. Nothing here touches `../Plugins/server` or the Modrinth profile.

```powershell
.\test-env\run.ps1 setup     # newest Purpur, offline mode, port 25599, MyGuiTester is op
.\test-env\run.ps1 server    # rebuild the plugin, start the server
.\test-env\run.ps1 client    # dev client as MyGuiTester, joins localhost:25599 directly
.\test-env\run.ps1 e2e       # scripted test against the running server
```

`server/` and `client/` are generated and ignored by git. Delete them to start clean.
The scripted test lives in `client-mc26/src/gametest`. Its screenshots land in the Gradle run folder under `client-mc26/build/run/clientGameTest/screenshots`.
