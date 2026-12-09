package com.jbmllnube.laborders.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** The OpenAPI document: one bearer scheme, required everywhere except sign-up and login. */
@Configuration
@Profile("!receiver")
class OpenApiConfiguration {

  static final String BEARER = "bearerAuth";

  @Bean
  OpenAPI laborders() {
    return new OpenAPI()
        .info(new Info().title("Lab orders issuing API").version("0.1.0").description(
            "Issue signed laboratory orders as SMART Health Links. Any front end or EMR is a client: create a doctor "
                + "account, log in for a bearer token, post a FHIR R4 source order (application/fhir+json) or the "
                + "simple JSON body, then sign it with the doctor's vault passphrase to get the link and QR."))
        .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP)
            .scheme("bearer").description("Token from POST /api/sessions")));
  }

  @Bean
  OpenApiCustomizer bearerRequiredExceptOnSignUpAndLogin() {
    return openApi -> openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, op) -> {
      boolean open = method == io.swagger.v3.oas.models.PathItem.HttpMethod.POST
          && ("/api/doctors".equals(path) || "/api/sessions".equals(path));
      if (!open) {
        op.addSecurityItem(new SecurityRequirement().addList(BEARER));
      }
    }));
  }
}
