package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.security.JwtTokenProvider;
import com.eternivity.taskreminder.service.AccountService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.function.Consumer;

/**
 * Called by the auth service only, when someone closes their Eternivity account: pause while they can still
 * change their mind, resume if they do, erase when the wait is over. Every call may safely be repeated.
 * A short-lived token signed by auth names the user and the action; a sign-in token does not work here.
 */
@RestController
@RequestMapping("/api/internal/account")
public class AccountController {

    private final AccountService accounts;
    private final JwtTokenProvider tokens;

    public AccountController(AccountService accounts, JwtTokenProvider tokens) {
        this.accounts = accounts;
        this.tokens = tokens;
    }

    @PostMapping("/pause")
    public ResponseEntity<Void> pause(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return run(authorization, "pause", accounts::pause);
    }

    @PostMapping("/resume")
    public ResponseEntity<Void> resume(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return run(authorization, "resume", accounts::resume);
    }

    @PostMapping("/erase")
    public ResponseEntity<Void> erase(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return run(authorization, "erase", accounts::erase);
    }

    private ResponseEntity<Void> run(String authorization, String action, Consumer<String> work) {
        String userId = tokens.accountRequestUser(authorization, action);
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        work.accept(userId);
        return ResponseEntity.noContent().build();
    }
}
