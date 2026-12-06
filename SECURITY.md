# Security Policy

## Scope & Design Guarantees

- **Zero Telemetry / Offline Only**: `LiubendouVault` requests **no `INTERNET` permission**. All cryptography, passphrase verification, and notes encryption happen strictly offline on-device.
- **Cryptography**:
  - Passphrases and NFC UIDs: Salted `PBKDF2WithHmacSHA256` (120,000 iterations, 128-bit random salt, constant-time comparison).
  - Encrypted Local Vault Notes: `AndroidKeyStore` hardware-backed `AES/GCM/NoPadding` (256-bit key, random 96-bit IV per write).
- **IPC Isolation**: `VaultStateProvider` enforces caller UID checks (`myUid`, `SYSTEM_UID`, `ROOT_UID`, `SHELL_UID`) on every `call()` invocation.
- **Bootloader Warning**: Never relock your device's Bootloader on a custom ROM unless the device officially supports custom `avb_custom_key` signing (e.g., Google Pixel with GrapheneOS).

## Reporting a Vulnerability

Please report security issues privately via GitHub Security Advisories on the repository rather than opening a public issue with exploit details.
