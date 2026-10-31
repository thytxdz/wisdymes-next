package com.wisdytech.mes.platform.security;

import com.wisdytech.mes.platform.BusinessException;

/**
 * 密码规则：8 到 64 位，同时包含字母和数字，不能和原密码相同。
 */
final class PasswordPolicy {

    static final int MIN_LENGTH = 8;
    static final int MAX_LENGTH = 64;

    private PasswordPolicy() {
    }

    static void check(String currentPassword, String newPassword) {
        boolean hasLetter = newPassword.chars().anyMatch(Character::isLetter);
        boolean hasDigit = newPassword.chars().anyMatch(Character::isDigit);
        if (newPassword.length() < MIN_LENGTH || newPassword.length() > MAX_LENGTH || !hasLetter || !hasDigit) {
            throw new BusinessException("platform.auth.passwordTooWeak", MIN_LENGTH);
        }
        if (newPassword.equals(currentPassword)) {
            throw new BusinessException("platform.auth.passwordUnchanged");
        }
    }
}
