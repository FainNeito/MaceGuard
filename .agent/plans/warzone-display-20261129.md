# Warzone display and pearl defaults
- Require No Ender Pearls disabled by default; preserve native cooldown and existing server configuration.
- Remove corrupt GUI symbols and align main menu headings with the server theme while retaining permissions, actions and menu navigation.
- Evidence: user screenshots show mojibake; source contains broken UTF-8 text. Local theme studio specifies crimson, copper, gold and cream.
- Verify: bundled configuration and full Maven tests; native client, existing configuration, menu organization and sound/message theme acceptance require further work.
- Offline Java 21 Maven verify: 681 tests passed. BUILD saved/reloaded modifier setting verified disabled; GUI and theme changes remain unmerged and not deployed.
- GUI groups enabled modifiers before disabled ones and uses the local studio palette for built-in menu markup and default message templates. Existing customized message files are preserved. No MaceGuard-specific sound mapping was found; no new sounds are claimed.
- Interactive preview is a simulation; no mobile-accessible hosting or native-client acceptance verified.
