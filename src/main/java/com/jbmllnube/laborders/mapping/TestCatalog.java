package com.jbmllnube.laborders.mapping;

import java.util.List;

/** Port: the clinic's whole test menu, which is also where LOINC mappings are looked up. */
public interface TestCatalog extends LoincMappingCatalog {

  /** Every test on the menu, in menu order, mapped or not. */
  List<CatalogTest> tests();
}
