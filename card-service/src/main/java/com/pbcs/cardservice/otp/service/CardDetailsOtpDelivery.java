package com.pbcs.cardservice.otp.service;

import java.util.UUID;

public interface CardDetailsOtpDelivery {

    void send(
            String ownerUserId,
            UUID cardReference,
            String otp
    );
}