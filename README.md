# SlashBlade ReClient

Client-side Forge 1.20.1 addon for SlashBlade:Resharped 1.9.65.

## Behavior

The addon injects at the start of Minecraft's use and attack actions. It captures the
current physical key state and sends SlashBlade's existing `MoveCommandMessage` before
Minecraft sends the corresponding vanilla interaction packet. SlashBlade remains
authoritative for combo selection and all gameplay effects.

## Build

```powershell
.\gradlew.bat :1.20.1-forge:build --console=plain
```

The output jar is created under `versions/1.20.1-forge/build/libs/`.