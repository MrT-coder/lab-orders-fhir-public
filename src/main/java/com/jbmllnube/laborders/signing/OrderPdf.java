package com.jbmllnube.laborders.signing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleEntryComponent;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Composition;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * Human-readable rendering of an order document. It is a view of the signed XML, never a source:
 * its stamp carries the SHA-256 of the signed XML so the lab can check that both belong together.
 */
public final class OrderPdf {

  /** Document information key holding the hex SHA-256 of the signed XML. */
  public static final String XML_HASH_KEY = "OrderXmlSha256";

  private static final float MARGIN = 50;
  private static final float LEADING = 14;

  private OrderPdf() {}

  public static byte[] render(Bundle order, String signedXmlSha256) {
    Composition sheet = (Composition) order.getEntryFirstRep().getResource();
    List<String> lines = new ArrayList<>();
    lines.add("Order: " + sheet.getIdentifier().getValue());
    lines.add("Date: " + sheet.getDateElement().getValueAsString());
    resources(order, Patient.class).forEach(p -> lines.add("Patient: " + p.getNameFirstRep().getNameAsSingleString()));
    resources(order, Practitioner.class)
        .forEach(d -> lines.add("Requested by: " + d.getNameFirstRep().getNameAsSingleString()));
    lines.add("");
    lines.add("Requested tests (LOINC / local code):");
    for (ServiceRequest request : resources(order, ServiceRequest.class)) {
      List<Coding> codings = request.getCode().getCoding();
      Coding loinc = codings.get(0);
      String local = codings.size() > 1 ? codings.get(1).getSystem() + "|" + codings.get(1).getCode() : "";
      lines.add("- " + loinc.getCode() + "  " + loinc.getDisplay());
      lines.add("    " + local);
    }

    try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PDPage page = new PDPage(PDRectangle.A4);
      document.addPage(page);
      PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
      PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
      PDType1Font mono = new PDType1Font(Standard14Fonts.FontName.COURIER);
      float top = page.getMediaBox().getHeight() - MARGIN;
      try (PDPageContentStream content = new PDPageContentStream(document, page)) {
        write(content, bold, 16, MARGIN, top, List.of(text(sheet.getTitle())));
        write(content, regular, 10, MARGIN, top - 2 * LEADING, lines);
        write(content, mono, 8, MARGIN, MARGIN + 2 * LEADING,
            List.of("Signed XML SHA-256: " + signedXmlSha256, "The signed XML is the order; this PDF is a view of it."));
      }
      PDDocumentInformation info = document.getDocumentInformation();
      info.setTitle(text(sheet.getTitle()));
      info.setCustomMetadataValue(XML_HASH_KEY, signedXmlSha256);
      document.save(out);
      return out.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException("Cannot render the order PDF", e);
    }
  }

  private static void write(PDPageContentStream content, PDType1Font font, float size, float x, float y,
      List<String> lines) throws IOException {
    content.beginText();
    content.setFont(font, size);
    content.setLeading(LEADING);
    content.newLineAtOffset(x, y);
    for (String line : lines) {
      content.showText(encodable(font, line));
      content.newLine();
    }
    content.endText();
  }

  /** Standard 14 fonts use WinAnsi; characters outside it are shown as '?'. */
  private static String encodable(PDType1Font font, String text) {
    StringBuilder out = new StringBuilder();
    text.codePoints().forEach(cp -> {
      String ch = new String(Character.toChars(cp));
      try {
        font.encode(ch);
        out.append(ch);
      } catch (IOException | IllegalArgumentException e) {
        out.append('?');
      }
    });
    return out.toString();
  }

  private static String text(String value) {
    return value == null ? "" : value;
  }

  private static <T> List<T> resources(Bundle bundle, Class<T> type) {
    return bundle.getEntry().stream().map(BundleEntryComponent::getResource)
        .filter(type::isInstance).map(type::cast).toList();
  }
}
