package fr.medilink.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import fr.medilink.core.WebSupport;
import org.springframework.context.annotation.Import;



@SpringBootApplication
@Import({WebSupport.class})

public class AuthApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthApplication.class, args);
    }
}
