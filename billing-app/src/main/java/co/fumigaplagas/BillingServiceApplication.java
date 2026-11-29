package co.fumigaplagas;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// Sin usuario/clave en memoria de Spring: la autenticacion es solo por JWT (lo emite iam-service).
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class BillingServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(BillingServiceApplication.class, args);
    }
}
