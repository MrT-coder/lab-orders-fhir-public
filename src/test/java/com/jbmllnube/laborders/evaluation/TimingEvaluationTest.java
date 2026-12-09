package com.jbmllnube.laborders.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.order.IssueLabOrder;
import com.jbmllnube.laborders.order.OrderDocumentXml;
import com.jbmllnube.laborders.receiver.HapiLabFhirStore;
import com.jbmllnube.laborders.receiver.LabFhirStore;
import com.jbmllnube.laborders.receiver.LabOrderMapper;
import com.jbmllnube.laborders.receiver.OpenShl;
import com.jbmllnube.laborders.receiver.Receipt;
import com.jbmllnube.laborders.receiver.ReceiveOrder;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.SignerCredential;
import com.jbmllnube.laborders.signing.TestCredentials;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.Test;

/**
 * Measurement 3, in-process part: time of each stage for a 20-test order, from the clinic's source order to
 * the Task in the lab's FHIR store. Signing uses the local DSS signer, not the FirmaSegura API, so network time
 * to a signing service is not included. The store is a HAPI server when {@code EVAL_LAB_FHIR_URL} is set (use one
 * the LIS does not poll), otherwise memory. Runs: {@code evaluation.runs} (default 3) after
 * {@code evaluation.warmup} (default 1) unmeasured ones. The wait for the LIS poll is measured live, not here.
 */
class TimingEvaluationTest {

  private static final int TESTS = 20;
  private static final String OWNER = "5b0c6f3e-8c0e-4b7a-9a43-2f7d9b1c6e01";
  private static final String[] STAGES = {"issue_document", "sign_xml_and_pdf", "issue_shl", "receive_and_store"};

  @Test
  void timesEachStageOfA20TestOrder() {
    int runs = Integer.getInteger("evaluation.runs", 3);
    int warmup = Integer.getInteger("evaluation.warmup", 1);
    String storeUrl = System.getenv("EVAL_LAB_FHIR_URL");
    LabFhirStore store = storeUrl == null || storeUrl.isBlank() ? new MemoryStore() : new HapiLabFhirStore(storeUrl);

    SignerCredential doctor = TestCredentials.doctor();
    IssueLabOrder issueOrder = new IssueLabOrder(new LoincResolver(ClinicCatalog.mappings()), Clock.systemUTC(),
        UUID::randomUUID);
    SignedOrderIssuer signer = new SignedOrderIssuer(new LocalDssSigner());
    EvaluationOrders.Files files = new EvaluationOrders.Files();
    IssueShl issueShl = new IssueShl(files, "https://orders.example.org/shl", Clock.systemUTC(), Duration.ofDays(30));
    ReceiveOrder receive = new ReceiveOrder(new OpenShl(files, "Synthetic Lab", Clock.systemUTC()),
        new LabOrderMapper(OWNER), store, "Synthetic Lab");
    Bundle source = ClinicCatalog.sourceOrder(ClinicCatalog.firstTests(TESTS));

    Map<String, List<Double>> millis = new LinkedHashMap<>();
    for (String stage : STAGES) {
      millis.put(stage, new ArrayList<>());
    }
    List<Double> total = new ArrayList<>();
    for (int run = 0; run < warmup + runs; run++) {
      long t0 = System.nanoTime();
      byte[] xml = OrderDocumentXml.write(issueOrder.issue(source)).getBytes(StandardCharsets.UTF_8);
      long t1 = System.nanoTime();
      SignedOrder signed = signer.sign(xml, doctor);
      long t2 = System.nanoTime();
      IssuedShl link = issueShl.issue(signed);
      long t3 = System.nanoTime();
      Receipt receipt = receive.receive(link.uri());
      long t4 = System.nanoTime();

      assertThat(receipt.alreadyReceived()).isFalse();
      assertThat(receipt.tests()).hasSize(TESTS);
      if (run >= warmup) {
        millis.get("issue_document").add(ms(t1 - t0));
        millis.get("sign_xml_and_pdf").add(ms(t2 - t1));
        millis.get("issue_shl").add(ms(t3 - t2));
        millis.get("receive_and_store").add(ms(t4 - t3));
        total.add(ms(t4 - t0));
      }
    }

    Map<String, Object> stages = new LinkedHashMap<>();
    millis.forEach((stage, values) -> stages.put(stage, summary(values)));
    stages.put("total", summary(total));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("measurement", "In-process time per stage for a 20-test order (milliseconds)");
    out.put("tests_per_order", TESTS);
    out.put("runs", runs);
    out.put("warmup_runs", warmup);
    out.put("store", storeUrl == null || storeUrl.isBlank() ? "memory" : "HAPI FHIR " + storeUrl);
    out.put("signer", "local DSS (no network to a signing service)");
    out.put("java", System.getProperty("java.version"));
    out.put("cpus", Runtime.getRuntime().availableProcessors());
    out.put("stages_ms", stages);
    EvaluationOutput.write("3-timing", out);
  }

  private static double ms(long nanos) {
    return nanos / 1_000_000.0;
  }

  private static Map<String, Object> summary(List<Double> values) {
    List<Double> sorted = values.stream().sorted().toList();
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("median", round(percentile(sorted, 50)));
    s.put("p95", round(percentile(sorted, 95)));
    s.put("min", round(sorted.get(0)));
    s.put("max", round(sorted.get(sorted.size() - 1)));
    return s;
  }

  /** Nearest-rank percentile. */
  private static double percentile(List<Double> sorted, int p) {
    int rank = (int) Math.ceil(p / 100.0 * sorted.size());
    return sorted.get(Math.max(0, rank - 1));
  }

  private static double round(double v) {
    return Math.round(v * 10) / 10.0;
  }

  private static final class MemoryStore implements LabFhirStore {
    private final Map<String, Resource> resources = new HashMap<>();

    @Override
    public Optional<Resource> read(String type, String id) {
      return Optional.ofNullable(resources.get(type + "/" + id));
    }

    @Override
    public void putAll(List<Resource> list) {
      list.forEach(r -> resources.put(r.fhirType() + "/" + r.getIdPart(), r));
    }
  }
}
