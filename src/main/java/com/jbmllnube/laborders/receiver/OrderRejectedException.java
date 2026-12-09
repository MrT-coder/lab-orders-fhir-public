package com.jbmllnube.laborders.receiver;

import java.util.List;

/** The link or the order it carries cannot be accepted. The message is safe to show to the lab. */
public final class OrderRejectedException extends RuntimeException {

  private final List<String> problems;

  public OrderRejectedException(String message) {
    this(message, List.of(message));
  }

  public OrderRejectedException(String message, List<String> problems) {
    super(message);
    this.problems = List.copyOf(problems);
  }

  public List<String> problems() {
    return problems;
  }
}
