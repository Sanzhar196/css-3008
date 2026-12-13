package org.narxoz.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;

@SpringBootApplication(scanBasePackages = "org.narxoz")
@EntityScan(basePackages = {"org.narxoz.parcel", "org.narxoz.tariff", "org.narxoz.notification"})
@OpenAPIDefinition(info = @Info(title = "PostTrack API",
        description = "Accounts, parcel registration and tracking, facility management, and notifications."))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class Application {
    public static void main(String[] args) {
        if (args.length == 1 && "--migrate-posttrack".equals(args[0])) {
            PostTrackDatabaseMigration.run();
            return;
        }
        SpringApplication.run(Application.class, args);
    }
}
