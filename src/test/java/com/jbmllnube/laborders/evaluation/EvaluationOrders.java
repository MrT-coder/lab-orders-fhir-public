package com.jbmllnube.laborders.evaluation;

import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import com.jbmllnube.laborders.receiver.ShlFileSource;
import com.jbmllnube.laborders.shl.ShlFileStore;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Orders and an in-memory SHL file store shared by the evaluation measurements. */
final class EvaluationOrders {

  private EvaluationOrders() {}

  /** The unsigned order document XML for the first {@code tests} tests of the clinic catalog. */
  static byte[] orderXml(int tests) {
    IssueLabOrder issue = new IssueLabOrder(new LoincResolver(ClinicCatalog.mappings()), Clock.systemUTC(),
        UUID::randomUUID);
    return OrderDocumentXml.write(issue.issue(ClinicCatalog.sourceOrder(ClinicCatalog.firstTests(tests))))
        .getBytes(StandardCharsets.UTF_8);
  }

  /** The issuer's store and the receiver's download in one: the HTTP round trip without HTTP. */
  static final class Files implements ShlFileStore, ShlFileSource {
    private final Map<String, String> files = new HashMap<>();

    @Override
    public void put(String id, String jwe) {
      files.put(id, jwe);
    }

    @Override
    public Optional<String> get(String id) {
      return Optional.ofNullable(files.get(id));
    }

    @Override
    public Optional<String> download(URI url, String recipient) {
      String path = url.toString();
      return get(path.substring(path.lastIndexOf('/') + 1));
    }
  }
}
