package com.oryavena.platform;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Public, unauthenticated, no database, no AI. The web app also ships these numbers in its bundle,
 * so they show even when this service is down.
 */
@RestController
public class EmergencyInfoController {
    record Contact(String number, String label) {
    }
    record Info(String country, List<Contact> contacts, String guidance, String reviewStatus) {
    }

    @GetMapping("/api/v1/public/emergency")
    Info emergency() {
        return new Info("IN",
                List.of(new Contact("112", "National emergency number (police, fire, medical)"),
                        new Contact("108", "Emergency ambulance (available in many states)"),
                        new Contact("14416", "Tele-MANAS mental health helpline")),
                "If someone's life may be in danger, call 112 now. Do not wait for this app.",
                "Numbers must be verified for each launch region before release.");
    }
}
