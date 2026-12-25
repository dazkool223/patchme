package bench;

import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Service;

@Service
public class Html {
    String clean(String text) {
        return Jsoup.clean(text, "https://example.org", Safelist.basic().preserveRelativeLinks(true));
    }
}
