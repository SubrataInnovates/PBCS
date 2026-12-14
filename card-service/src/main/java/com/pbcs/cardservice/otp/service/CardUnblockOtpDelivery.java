package com.pbcs.cardservice.otp.service;

import java.util.UUID;

public interface CardUnblockOtpDelivery {

    void send(
            String ownerUserId,
            UUID cardReference,
            String otp
    );
}