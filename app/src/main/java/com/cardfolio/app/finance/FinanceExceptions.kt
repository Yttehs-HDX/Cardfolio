package com.cardfolio.app.finance

class InvalidCurrencyException(val currencyCode: String) :
    IllegalArgumentException("Unknown ISO 4217 currency: $currencyCode")

class CurrencyMismatchException(val leftCurrency: String, val rightCurrency: String) :
    IllegalArgumentException("Currency mismatch: $leftCurrency and $rightCurrency")

class MoneyParseException(val input: String, reason: String) :
    IllegalArgumentException("Cannot parse money \"$input\": $reason")

class MoneyOverflowException(operation: String) :
    ArithmeticException("Money overflow during $operation")

class ProfileNotFoundException(val profileId: String) :
    IllegalStateException("Profile not found: $profileId")

class ManualProfileRequiredException(val profileId: String, val actualSource: String) :
    IllegalStateException("Profile $profileId is $actualSource; manual finance operations require MANUAL")

class AccountNotFoundException(val profileId: String, val accountId: String) :
    IllegalStateException("Account $accountId not found in profile $profileId")

class EntryNotInProfileException(val profileId: String, val entryId: String) :
    IllegalStateException("Wallet entry $entryId does not belong to profile $profileId")

class TransactionNotFoundException(val accountId: String, val transactionId: String) :
    IllegalStateException("Transaction $transactionId not found in account $accountId")
