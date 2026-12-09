package com.jbmllnube.laborders.web;

import static org.springframework.web.util.HtmlUtils.htmlEscape;

import com.jbmllnube.laborders.receiver.LabStoreException;
import com.jbmllnube.laborders.receiver.OrderRejectedException;
import com.jbmllnube.laborders.receiver.Receipt;
import com.jbmllnube.laborders.receiver.ReceiveOrder;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * The lab's receiver page (S2): paste the link or upload a photo of the QR, and see whether the order
 * was received, who signed it, its tests and any warning. There is no login, so a POST from another
 * origin is refused: a web page elsewhere cannot make the lab's browser write orders (S4).
 */
@Controller
@Profile("receiver")
class ReceiverController {

  private final ReceiveOrder receive;

  ReceiverController(ReceiveOrder receive) {
    this.receive = receive;
  }

  @GetMapping("/receiver")
  ResponseEntity<String> form() {
    return html(HttpStatus.OK, "");
  }

  @PostMapping("/receiver")
  ResponseEntity<String> submit(@RequestParam(name = "link", required = false) String link,
      @RequestParam(name = "qr", required = false) MultipartFile qr, HttpServletRequest request) throws IOException {
    if (!sameOrigin(request)) {
      return html(HttpStatus.FORBIDDEN, "<p class=\"bad\">Refused: the form was sent from another site.</p>");
    }
    try {
      String text = link != null && !link.isBlank() ? link
          : qr != null && !qr.isEmpty() ? QrImages.text(qr.getBytes()) : null;
      if (text == null) {
        throw new OrderRejectedException("Paste a link or upload a photo of the QR code");
      }
      return html(HttpStatus.OK, receipt(receive.receive(text)));
    } catch (OrderRejectedException e) {
      return html(HttpStatus.UNPROCESSABLE_CONTENT, "<h2 class=\"bad\">Order rejected</h2>" + list(e.problems()));
    } catch (LabStoreException e) {
      return html(HttpStatus.BAD_GATEWAY,
          "<h2 class=\"bad\">Order verified but not stored</h2><p>" + htmlEscape(e.getMessage()) + "</p>");
    } catch (RuntimeException e) {
      // Last resort: never a 500 page for something a link or image caused.
      return html(HttpStatus.UNPROCESSABLE_CONTENT, "<h2 class=\"bad\">Order rejected</h2><p>The order could not be read</p>");
    }
  }

  private static String receipt(Receipt r) {
    String title = r.alreadyReceived() ? "Already received" : "Order received";
    return "<h2 class=\"ok\">" + title + "</h2>"
        + "<p>Signed by: " + htmlEscape(r.signerSubject()) + "</p>"
        + "<p>Task: " + htmlEscape(r.taskId()) + "</p>"
        + "<h3>Tests</h3>" + list(r.tests())
        + (r.warnings().isEmpty() ? "" : "<h3>Warnings</h3>" + list(r.warnings()));
  }

  private static String list(List<String> items) {
    StringBuilder out = new StringBuilder("<ul>");
    items.forEach(i -> out.append("<li>").append(htmlEscape(i)).append("</li>"));
    return out.append("</ul>").toString();
  }

  /** No Origin (curl, old clients) is allowed; a browser always sends it on a cross-site POST. */
  static boolean sameOrigin(HttpServletRequest request) {
    if ("cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
      return false;
    }
    String origin = request.getHeader("Origin");
    if (origin == null) {
      return true;
    }
    int port = request.getServerPort();
    boolean defaultPort = ("http".equals(request.getScheme()) && port == 80)
        || ("https".equals(request.getScheme()) && port == 443);
    String self = request.getScheme() + "://" + request.getServerName() + (defaultPort ? "" : ":" + port);
    return self.equalsIgnoreCase(origin);
  }

  private static ResponseEntity<String> html(HttpStatus status, String result) {
    String page = """
        <!DOCTYPE html>
        <html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>Lab order receiver</title>
        <style>
        body{font-family:system-ui,sans-serif;max-width:42rem;margin:1.5rem auto;padding:0 1rem;line-height:1.5;color:#1f2933}
        h1{font-size:1.6rem}textarea{width:100%;box-sizing:border-box;font:inherit;padding:.5rem}
        button{font:inherit;padding:.65rem 1.1rem;border:1px solid #52606d;border-radius:.4rem;background:#fff;cursor:pointer;min-height:2.75rem}
        button.primary{background:#1f4e79;border-color:#1f4e79;color:#fff}
        button:focus-visible,textarea:focus-visible,input:focus-visible{outline:3px solid #2b7bbf;outline-offset:2px}
        #scan-box video{width:100%;max-height:60vh;background:#000;border-radius:.4rem;margin-bottom:.5rem}
        #scan-status{min-height:1.5rem;font-weight:600}
        .actions{display:flex;flex-wrap:wrap;gap:.75rem;align-items:center;margin:.75rem 0}
        .ok{color:#1a7f37}.bad{color:#b42318}
        </style></head><body>
        <h1>Receive a lab order</h1>
        <form id="receive-form" method="post" action="/receiver" enctype="multipart/form-data">
        <div class="actions">
        <button type="button" id="scan-start" class="primary" hidden>Scan QR with the camera</button>
        <label>or choose a photo of the QR <input type="file" id="qr-photo" name="qr" accept="image/*" capture="environment"></label>
        </div>
        <div id="scan-box" hidden>
        <video id="scan-video" playsinline muted aria-label="Camera preview"></video>
        <p><button type="button" id="scan-stop">Stop the camera</button></p>
        </div>
        <p id="scan-status" role="status" aria-live="polite"></p>
        <p><label for="link">Or paste the link</label><br><textarea id="link" name="link" rows="3" placeholder="shlink:/..."></textarea></p>
        <p><button type="submit" class="primary">Receive</button></p>
        </form>
        <script src="/lab-receiver/jsQR.js"></script>
        <script src="/lab-receiver/scan.js"></script>
        """ + result + "</body></html>";
    return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(page);
  }
}
