package community.lostlink;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import jakarta.servlet.http.HttpSession;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.Map;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/reports")
public class ReportQrController {
  private final JdbcTemplate db;

  public ReportQrController(JdbcTemplate db) { this.db = db; }

  @PostMapping(value = "/{id}/qr", produces = MediaType.IMAGE_PNG_VALUE)
  public byte[] qr(@PathVariable long id, @RequestBody Map<String, String> body, HttpSession session) throws Exception {
    if (!(session.getAttribute("memberId") instanceof Number member))
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in first");
    var owners = db.queryForList("SELECT owner_id FROM reports WHERE id = ?", Long.class, id);
    if (owners.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not found");
    if (owners.get(0) != member.longValue())
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the reporter can print a label");
    String url = body.getOrDefault("url", "");
    try {
      URI uri = URI.create(url);
      if (!java.util.Set.of("https", "http").contains(uri.getScheme()) || uri.getHost() == null ||
          url.length() > 500 || !("report=" + id).equals(uri.getRawQuery()) || uri.getFragment() != null)
        throw new IllegalArgumentException();
    } catch (RuntimeException error) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid report link");
    }
    var matrix = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 400, 400,
      Map.of(EncodeHintType.MARGIN, 4));
    var image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < matrix.getHeight(); y++)
      for (int x = 0; x < matrix.getWidth(); x++)
        image.setRGB(x, y, matrix.get(x, y) ? 0xff000000 : 0xffffffff);
    var output = new ByteArrayOutputStream();
    ImageIO.write(image, "PNG", output);
    return output.toByteArray();
  }
}
