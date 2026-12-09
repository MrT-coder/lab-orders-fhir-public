package com.jbmllnube.laborders.web;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.NotFoundException;
import com.google.zxing.ReaderException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.jbmllnube.laborders.receiver.OrderRejectedException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Reads the text of a QR code from an uploaded photo. Dimensions are checked before pixels are decoded. */
final class QrImages {

  static final int MAX_SIDE = 4000;

  private QrImages() {}

  static String text(byte[] image) {
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
      Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
      if (readers == null || !readers.hasNext()) {
        throw new OrderRejectedException("Cannot read a QR code in the image");
      }
      ImageReader reader = readers.next();
      try {
        reader.setInput(in, true, true);
        if (reader.getWidth(0) > MAX_SIDE || reader.getHeight(0) > MAX_SIDE) {
          throw new OrderRejectedException("QR image is too large");
        }
        BufferedImage pixels = reader.read(0);
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(pixels))),
            Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
      } finally {
        reader.dispose();
      }
    } catch (NotFoundException e) {
      throw new OrderRejectedException("Cannot read a QR code in the image");
    } catch (ReaderException | IOException | RuntimeException e) {
      if (e instanceof OrderRejectedException rejected) {
        throw rejected;
      }
      throw new OrderRejectedException("Cannot read a QR code in the image");
    }
  }
}
