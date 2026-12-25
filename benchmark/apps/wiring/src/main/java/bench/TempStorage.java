package bench;

import com.google.common.io.Files;
import org.springframework.stereotype.Component;

@Component
public class TempStorage implements Storage {
    @Override
    @SuppressWarnings("deprecation")
    public String create() {
        return Files.createTempDir().getName();
    }
}
