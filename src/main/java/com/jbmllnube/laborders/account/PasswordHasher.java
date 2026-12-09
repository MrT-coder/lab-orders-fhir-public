package com.jbmllnube.laborders.account;

/** Port: one-way password hashing (the adapter uses Argon2id). */
public interface PasswordHasher {

  String hash(String password);

  boolean matches(String password, String hash);
}
