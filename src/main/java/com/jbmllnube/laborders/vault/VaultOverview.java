package com.jbmllnube.laborders.vault;

import java.time.Instant;
import java.util.List;

/** Which secrets a doctor has sealed and whether the vault is locked by too many wrong passphrases. */
public record VaultOverview(List<SecretInfo> secrets, boolean locked, Instant lockedUntil) {}
