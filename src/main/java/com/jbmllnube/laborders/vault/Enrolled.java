package com.jbmllnube.laborders.vault;

/** The result of sealing a secret: its info and whether it replaced one of the same kind. */
public record Enrolled(SecretInfo info, boolean replaced) {}
