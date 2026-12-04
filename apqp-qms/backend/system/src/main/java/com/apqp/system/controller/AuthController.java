package com.apqp.system.controller;

import com.apqp.common.core.R;
import com.apqp.system.dto.ChangePasswordRequest;
import com.apqp.system.dto.LoginRequest;
import com.apqp.system.dto.LoginResult;
import com.apqp.system.dto.UserProfile;
import com.apqp.system.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public R<LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return R.ok(authService.login(request));
    }

    @PostMapping("/logout")
    public R<Void> logout() {
        authService.logout();
        return R.ok();
    }

    @GetMapping("/me")
    public R<UserProfile> me() {
        return R.ok(authService.currentProfile());
    }

    /** 自助修改密码：成功后当前会话全部失效，前端需跳转登录页。 */
    @PostMapping("/password")
    public R<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(request.oldPassword(), request.newPassword());
        return R.ok();
    }
}
