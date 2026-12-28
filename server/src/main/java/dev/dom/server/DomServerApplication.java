package dev.dom.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

import dev.dom.server.tools.PasswordResetCli;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class DomServerApplication {

	public static void main(String[] args) {
		if (args.length > 0 && "reset-password".equals(args[0])) {
			System.exit(PasswordResetCli.run(args));
		}
		SpringApplication.run(DomServerApplication.class, args);
	}

}
