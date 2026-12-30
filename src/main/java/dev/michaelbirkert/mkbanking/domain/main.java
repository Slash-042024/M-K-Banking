package dev.michaelbirkert.mkbanking.domain;

public class main {

    public static void main(String[] args) {

        Account firstAccount =
                new Account("Mike", AccountType.CHECKING);

        Account secondAccount =
                new Account("Kristian", AccountType.SAVINGS);

        System.out.println(firstAccount.getOwnerName());
        System.out.println(firstAccount.getAccountType());

        System.out.println(secondAccount.getOwnerName());
        System.out.println(secondAccount.getAccountType());
    }
}