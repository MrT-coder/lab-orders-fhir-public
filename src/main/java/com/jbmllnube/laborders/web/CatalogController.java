package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.mapping.CatalogTest;
import com.jbmllnube.laborders.mapping.TestCatalog;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The clinic's test menu, with whether each test can be ordered (it has a reviewed LOINC mapping). */
@RestController
@RequestMapping("/api/catalog")
@Profile("!receiver")
class CatalogController {

  private final TestCatalog catalog;
  private final BearerAuth auth;

  CatalogController(TestCatalog catalog, BearerAuth auth) {
    this.catalog = catalog;
    this.auth = auth;
  }

  record TestView(String code, String localSystem, String name, String loincCode, String loincDisplay,
      boolean orderable) {}

  @GetMapping
  @Operation(summary = "List the clinic's tests", description = "Every test on the menu with its LOINC code. "
      + "orderable is true only when the mapping was reviewed by a person; other tests cannot be ordered.")
  List<TestView> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
    auth.authenticate(authorization);
    return catalog.tests().stream().map(CatalogController::view).toList();
  }

  private static TestView view(CatalogTest test) {
    return new TestView(test.local().code(), test.local().system(), test.name(),
        test.mapping() == null ? null : test.mapping().loincCode(),
        test.mapping() == null ? null : test.mapping().loincDisplay(), test.orderable());
  }
}
