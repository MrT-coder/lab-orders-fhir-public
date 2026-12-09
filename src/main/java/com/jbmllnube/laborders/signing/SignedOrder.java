package com.jbmllnube.laborders.signing;

/** The two signed artifacts of one order: the XAdES-signed XML (source of truth) and its PAdES-signed PDF. */
public record SignedOrder(byte[] xml, byte[] pdf) {}
