package br.com.fiap.postech.soat16.billing.payment.adapter.out.messaging;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.UUID;

import javax.imageio.ImageIO;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import io.quarkus.mailer.Mail;

/** E-mail da cobrança: o QR gerado do {@code qr_data} e o mesmo código em texto. */
final class ChargeEmail {
    private static final String QR_CONTENT_ID = "qr-cobranca@oficina";
    private static final int QR_SIZE_PIXELS = 360;
    private static final int BLACK = 0x000000;
    private static final int WHITE = 0xFFFFFF;

    private ChargeEmail() {
    }

    static Mail compose(String recipient, BigDecimal amount, UUID chargeId, String qrData) {
        String value = amount.toPlainString();
        String text = String.join("\n",
                "Sua cobrança de R$ " + value + " está disponível.",
                "Pague com o app do Mercado Pago lendo o QR em anexo ou usando o código abaixo:",
                "", qrData, "",
                "Identificação da cobrança: " + chargeId, "");
        String html = "<p>Sua cobrança de <strong>R$ " + value + "</strong> está disponível.</p>"
                + "<p>Pague com o app do Mercado Pago lendo o QR:</p>"
                + "<p><img src=\"cid:" + QR_CONTENT_ID + "\" alt=\"QR de pagamento\" width=\"" + QR_SIZE_PIXELS + "\"></p>"
                + "<p>Identificação da cobrança: " + chargeId + "</p>";
        return Mail.withText(recipient, "Cobrança da ordem de serviço", text).setHtml(html)
                .addInlineAttachment("qr-cobranca.png", png(qrData), "image/png", "<" + QR_CONTENT_ID + ">");
    }

    private static byte[] png(String qrData) {
        try (var output = new ByteArrayOutputStream()) {
            BitMatrix matrix = new QRCodeWriter().encode(qrData, BarcodeFormat.QR_CODE, QR_SIZE_PIXELS, QR_SIZE_PIXELS);
            var image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    image.setRGB(x, y, matrix.get(x, y) ? BLACK : WHITE);
                }
            }
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (WriterException exception) {
            throw new IllegalStateException("Unable to encode the charge QR", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to write the charge QR image", exception);
        }
    }
}
