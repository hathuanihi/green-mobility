package com.greenmobility.modules.payment.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.time.Instant;
import java.util.UUID;

public class WithdrawalDtos {

    public record CreateWithdrawalRequest(
            long amountVnd,
            String bankCode,
            @JsonAlias({"bankAccountNumber", "bank_account_number"}) String accountNo,
            @JsonAlias({"accountHolderName", "account_holder_name"}) String accountHolder
    ) {}

    public record WithdrawalResponse(
            UUID id,
            UUID driverUserId,
            long amountVnd,
            String bankCode,
            String bankAccountLast4,
            String accountHolderName,
            String status,
            Instant createdAt,
            Instant reviewedAt,
            String rejectReason
    ) {}

    public record RejectWithdrawalRequest(
            String reason
    ) {}

    public record ApproveWithdrawalRequest(
            String bankReference
    ) {}
}

