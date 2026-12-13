package org.narxoz.parcel;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.WriterException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

final class ParcelLabelImages {
    private ParcelLabelImages() {}

    static byte[] png(String trackingNumber, BarcodeFormat format) throws IOException, WriterException {
        boolean qr = format == BarcodeFormat.QR_CODE;
        var bits = new MultiFormatWriter().encode(trackingNumber, format,
                qr ? 320 : 1120, qr ? 320 : 220, Map.of(EncodeHintType.MARGIN, qr ? 4 : 30));
        var image = new BufferedImage(bits.getWidth(), bits.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
        int[] pixels = new int[bits.getWidth()];
        for (int y = 0; y < bits.getHeight(); y++) {
            for (int x = 0; x < bits.getWidth(); x++) {
                pixels[x] = bits.get(x, y) ? 0xFF000000 : 0xFFFFFFFF;
            }
            image.setRGB(0, y, bits.getWidth(), 1, pixels, 0, bits.getWidth());
        }

        var png = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", png)) {
            throw new IOException("PNG encoder unavailable");
        }
        return png.toByteArray();
    }
}
