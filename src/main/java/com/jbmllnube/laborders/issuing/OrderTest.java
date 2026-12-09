package com.jbmllnube.laborders.issuing;

/** One ordered test as it was resolved when the order was created: the clinic's code and the LOINC code sent. */
public record OrderTest(String localSystem, String localCode, String loincCode, String loincDisplay) {}
