package fr.medilink.record;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import fr.medilink.core.WebSupport;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import fr.medilink.core.Outbox;

@SpringBootApplication
@Import({WebSupport.class, Outbox.class})
@EnableScheduling
public class RecordApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecordApplication.class, args);
    }
}
