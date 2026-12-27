package com.example.project.global.email;

import com.example.project.global.exception.CustomException;

/** 하루에 보낼 수 있는 인증번호를 다 썼다. 429 로 답한다. */
public class EmailSendLimitException extends CustomException {

    public EmailSendLimitException(String message, String code) {
        super(message, code);
    }
}
