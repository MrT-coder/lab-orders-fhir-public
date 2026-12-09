package com.jbmllnube.laborders.shl;

import java.time.Instant;

/** A SMART Health Link handed to the patient: the {@code shlink:/} URI and its QR as PNG. */
public record IssuedShl(String id, String uri, Instant exp, byte[] qrPng) {}
