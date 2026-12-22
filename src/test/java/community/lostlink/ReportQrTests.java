package community.lostlink;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.io.ByteArrayInputStream;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:qr-test;DB_CLOSE_DELAY=-1")
class ReportQrTests {
  @Autowired JdbcTemplate db;
  @Autowired ReportQrController controller;

  @Test
  void ownerCanGenerateReadableLabel() throws Exception {
    long id = db.queryForObject("SELECT MIN(id) FROM reports", Long.class);
    long owner = db.queryForObject("SELECT owner_id FROM reports WHERE id = ?", Long.class, id);
    var session = new MockHttpSession();
    session.setAttribute("memberId", owner);
    String url = "https://example.com/?report=" + id;
    byte[] png = controller.qr(id, Map.of("url", url), session);
    var image = ImageIO.read(new ByteArrayInputStream(png));
    int w = image.getWidth(), h = image.getHeight();
    var source = new RGBLuminanceSource(w, h, image.getRGB(0, 0, w, h, null, 0, w));
    assertEquals(url, new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText());
    assertThrows(ResponseStatusException.class, () -> controller.qr(id, Map.of("url", url), new MockHttpSession()));
  }
}
