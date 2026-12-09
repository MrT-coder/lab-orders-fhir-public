package com.jbmllnube.laborders.emr;

import java.util.List;

/**
 * Port: the lab orders an EMR holds for one doctor, identified by the doctor's id in our service (S5). The adapter
 * decides how the EMR links its own users to that id; the domain only sees the orders.
 */
public interface EmrOrders {

  /** The active lab orders requested by the doctor, one {@link EmrOrder} per encounter, newest first. */
  List<EmrOrder> activeFor(String doctorId);
}
