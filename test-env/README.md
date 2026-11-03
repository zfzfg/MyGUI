# Test environment

A throwaway Purpur server and Fabric client. Nothing here touches `../Plugins/server` or the Modrinth profile.

```powershell
.\test-env\run.ps1 setup          # Purpur for minecraft_version, offline mode, port 25599, MyGuiTester is op
.\test-env\run.ps1 server         # rebuild the plugin, start the server
.\test-env\run.ps1 client         # dev client as MyGuiTester, joins localhost:25599 directly
.\test-env\run.ps1 e2e            # scripted test against the running server
.\test-env\run.ps1 smoke          # real server in test-env/smoke, no client: fresh start, damaged data, restart
.\test-env\run.ps1 e2e-full       # clean server, scripted test, stops the server, checks the log
.\test-env\run.ps1 release-check  # build with all tests, then smoke and e2e-full
.\test-env\run.ps1 render -File x.json [-Values v.json]  # picture of a GUI file in test-env\render, no server needed
```

`server/`, `client/` and `smoke/` are generated and ignored by git. Delete them to start clean.
`e2e-full` deletes `server/plugins/MyGUI` before each run, and the scripted test takes the operator rights away at its end.
`sample-plugin/` is a real Gradle module (`:sample-plugin`) and the example in [docs/PLUGIN_API.md](../docs/PLUGIN_API.md). `run.ps1` copies it to these servers, nothing ships it.
See [docs/TESTING.md](../docs/TESTING.md) for what each run proves.
The scripted test lives in `client-mc26/src/gametest`. Its screenshots land in the Gradle run folder under `client-mc26/build/run/clientGameTest/screenshots`.
