package com.pbcs.cardservice.otp.service;

import java.util.UUID;

public interface DeactivationOtpDelivery {

    void send(
            String ownerUserId,
            UUID cardReference,
            String otp
    );
}