
package com.pbcs.cardservice.card.entity;

import java.math.BigDecimal;
import com.pbcs.cardservice.exception.BusinessException;
import com.pbcs.cardservice.exception.ErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import java.math.RoundingMode;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.pbcs.cardservice.card.enums.CardStatus;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "cards")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Card {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "card_reference", nullable = false, unique = true, length = 36, updatable = false)
	private String cardReference;

	@Column(name = "owner_user_id", nullable = false, length = 128, updatable = false)
	private String ownerUserId;

	@Column(name = "card_holder_name", nullable = false, length = 100)
	private String cardHolderName;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "last_four_digits", nullable = false, length = 4, updatable = false)
	private String lastFourDigits;

	@Column(name = "balance", nullable = false, precision = 19, scale = 2)
	private BigDecimal balance;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "currency", nullable = false, length = 3, updatable = false)
	private String currency;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "status", nullable = false, length = 25)
	private CardStatus status;

	@Column(name = "expiry_date", nullable = false)
	private LocalDate expiryDate;

	@Version
	@Column(name = "version", nullable = false)
	private Long version;

	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;
	@Column(name = "failed_otp_attempts", nullable = false)
	private int failedOtpAttempts = 0;

	@Column(name = "blocked_at")
	private LocalDateTime blockedAt;

	@Column(name = "otp_locked_until")
	private LocalDateTime otpLockedUntil;

	@Column(name = "activated_at")
	private LocalDateTime activatedAt;

	@Column(name = "deactivated_at")
	private LocalDateTime deactivatedAt;

	public static Card create(String ownerUserId, String cardHolderName, String lastFourDigits, LocalDate expiryDate) {

		if (ownerUserId == null || ownerUserId.isBlank() || ownerUserId.length() > 128) {
			throw new IllegalArgumentException("Invalid user ID");
		}

		if (cardHolderName == null || cardHolderName.isBlank() || cardHolderName.length() > 100) {
			throw new IllegalArgumentException("Invalid cardholder name");
		}

		if (lastFourDigits == null || !lastFourDigits.matches("[0-9]{4}")) {
			throw new IllegalArgumentException("Invalid last four digits");
		}

		Objects.requireNonNull(expiryDate, "Expiry date is required");

		Card card = new Card();

		card.cardReference = UUID.randomUUID().toString();
		card.ownerUserId = ownerUserId;
		card.cardHolderName = cardHolderName;
		card.lastFourDigits = lastFourDigits;
		card.expiryDate = expiryDate;
		card.balance = BigDecimal.ZERO.setScale(2);
		card.currency = "INR";
		card.status = CardStatus.PENDING_ACTIVATION;

		return card;
	}

	@PrePersist
	private void onCreate() {

		LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

		this.createdAt = now;
		this.updatedAt = now;
	}

	@PreUpdate
	private void onUpdate() {

		this.updatedAt = LocalDateTime.now(ZoneOffset.UTC);
	}

	public void activate(LocalDate today) {

		if (status != CardStatus.PENDING_ACTIVATION && status != CardStatus.INACTIVE) {

			throw new BusinessException(ErrorCode.INVALID_CARD_STATUS);
		}

		if (isExpired(today)) {

			throw new BusinessException(ErrorCode.CARD_EXPIRED);
		}

		this.status = CardStatus.ACTIVE;
	}

	public void deactivate() {

		if (status != CardStatus.ACTIVE) {

			throw new BusinessException(ErrorCode.INVALID_CARD_STATUS);
		}

		this.status = CardStatus.INACTIVE;
	}

	public void block() {

		if (status != CardStatus.ACTIVE) {

			throw new BusinessException(ErrorCode.INVALID_CARD_STATUS);
		}

		this.status = CardStatus.BLOCKED;
	}

	public boolean isExpired(LocalDate today) {

		Objects.requireNonNull(today, "Date is required");

		return today.isAfter(this.expiryDate);
	}

	public void validateActiveCard(LocalDate today) {

		if (status != CardStatus.ACTIVE) {

			throw new BusinessException(ErrorCode.CARD_NOT_ACTIVE);
		}

		if (isExpired(today)) {

			throw new BusinessException(ErrorCode.CARD_EXPIRED);
		}
	}

	private static final BigDecimal MAX_TRANSACTION_AMOUNT = new BigDecimal("50000.00");

	private static final BigDecimal MAX_CARD_BALANCE = new BigDecimal("100000.00");

	public void reload(BigDecimal amount, LocalDate today) {

		validateActiveCard(today);

		BigDecimal validAmount = validateAmount(amount);

		BigDecimal newBalance = this.balance.add(validAmount);

		if (newBalance.compareTo(MAX_CARD_BALANCE) > 0) {

			throw new BusinessException(ErrorCode.BALANCE_LIMIT_EXCEEDED);
		}

		this.balance = newBalance;
	}

	public void debit(BigDecimal amount, LocalDate today) {

		validateActiveCard(today);

		BigDecimal validAmount = validateAmount(amount);

		if (this.balance.compareTo(validAmount) < 0) {

			throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE);
		}

		this.balance = this.balance.subtract(validAmount);
	}

	private BigDecimal validateAmount(BigDecimal amount) {

		if (amount == null || amount.signum() <= 0) {

			throw new BusinessException(ErrorCode.INVALID_AMOUNT);
		}

		BigDecimal normalizedAmount;

		try {

			normalizedAmount = amount.setScale(2, RoundingMode.UNNECESSARY);

		} catch (ArithmeticException ex) {

			throw new BusinessException(ErrorCode.INVALID_AMOUNT);
		}

		if (normalizedAmount.compareTo(MAX_TRANSACTION_AMOUNT) > 0) {

			throw new BusinessException(ErrorCode.TRANSACTION_LIMIT_EXCEEDED);
		}

		return normalizedAmount;
	}

	public boolean isOtpLocked(LocalDateTime now) {

		return otpLockedUntil != null && now.isBefore(otpLockedUntil);
	}

	public void validateOtpNotLocked(LocalDateTime now) {

		if (isOtpLocked(now)) {

			throw new BusinessException(ErrorCode.OTP_VERIFICATION_LOCKED);
		}
	}

	public void recordFailedOtpAttempt(LocalDateTime now) {

	    validateOtpNotLocked(now);

	    // Reset attempts once the previous cooldown completes.
	    if (otpLockedUntil != null
	            && !now.isBefore(otpLockedUntil)
	            && failedOtpAttempts == 3) {

	        failedOtpAttempts = 0;

	        // Preserve recovery eligibility for blocked cards.
	        if (status != CardStatus.BLOCKED) {

	            otpLockedUntil = null;
	        }
	    }

	    failedOtpAttempts = Math.min(
	            failedOtpAttempts + 1,
	            3
	    );

	    if (failedOtpAttempts >= 3) {

	        applyOtpSecurityLock(now);
	    }
	}

	public void applyOtpSecurityLock(LocalDateTime now) {

		if (isOtpLocked(now)) {
			return;
		}

		failedOtpAttempts = 3;

		otpLockedUntil = now.plusHours(24);

		if (status == CardStatus.ACTIVE) {

			status = CardStatus.BLOCKED;

			blockedAt = now;
		}
	}

	public void resetOtpFailures(LocalDateTime now) {

		validateOtpNotLocked(now);

		failedOtpAttempts = 0;

		otpLockedUntil = null;
	}

	public void activateWithOtp(LocalDateTime now) {

		validateOtpNotLocked(now);

		// Reuse existing card activation business logic
		activate(now.toLocalDate());

		activatedAt = now;

		resetOtpFailures(now);
	}

	public void deactivateWithOtp(LocalDateTime now) {

		validateOtpNotLocked(now);

		// Reuse existing deactivation logic
		deactivate();

		deactivatedAt = now;

		resetOtpFailures(now);
	}
	public void validateUnblockEligibility(LocalDateTime now) {

	    if (status != CardStatus.BLOCKED) {

	        throw new BusinessException(
	                ErrorCode.INVALID_CARD_STATUS
	        );
	    }

	    if (blockedAt == null || otpLockedUntil == null) {

	        throw new BusinessException(
	                ErrorCode.INVALID_CARD_STATUS
	        );
	    }

	    validateOtpNotLocked(now);

	    if (isExpired(now.toLocalDate())) {

	        throw new BusinessException(
	                ErrorCode.CARD_EXPIRED
	        );
	    }
	}
	public void unblockWithOtp(LocalDateTime now) {

	    validateUnblockEligibility(now);

	    resetOtpFailures(now);

	    this.status = CardStatus.ACTIVE;

	    this.blockedAt = null;

	    this.activatedAt = now;
	}

}
