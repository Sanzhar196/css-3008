package org.narxoz.parcel;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/parcels")
@SecurityRequirement(name = "bearerAuth")
public class ParcelLabelController {
    private final ParcelService parcels;

    public ParcelLabelController(ParcelService parcels) {
        this.parcels = parcels;
    }

    @GetMapping("/lookup")
    @Operation(summary = "Find a parcel by its exact PostTrack tracking number")
    public ParcelResponse lookup(@RequestParam(defaultValue = "") String trackingNumber, Authentication auth) {
        return parcels.lookup(auth, trackingNumber);
    }

    @GetMapping("/{id}/label/qr")
    @Operation(summary = "Generate a PNG QR code with the parcel tracking number")
    public ResponseEntity<byte[]> qr(@PathVariable UUID id, Authentication auth) throws IOException, WriterException {
        return image(id, auth, BarcodeFormat.QR_CODE, "qr");
    }

    @GetMapping("/{id}/label/barcode")
    @Operation(summary = "Generate a PNG Code 128 barcode with the parcel tracking number")
    public ResponseEntity<byte[]> barcode(@PathVariable UUID id, Authentication auth) throws IOException, WriterException {
        return image(id, auth, BarcodeFormat.CODE_128, "barcode");
    }

    private ResponseEntity<byte[]> image(UUID id, Authentication auth, BarcodeFormat format, String suffix)
            throws IOException, WriterException {
        String tracking = parcels.get(auth, id).trackingNumber();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(tracking + "-" + suffix + ".png").build().toString())
                .body(ParcelLabelImages.png(tracking, format));
    }
}
