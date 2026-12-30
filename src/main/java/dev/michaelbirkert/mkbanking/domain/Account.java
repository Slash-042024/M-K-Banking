package dev.michaelbirkert.mkbanking.domain;

public class Account {

    private final String ownerName;
    private final AccountType accountType;

    public Account(String name, AccountType type) {
        ownerName = name;
        accountType = type;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public AccountType getAccountType() {
        return accountType;
    }
}