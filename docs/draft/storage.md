# Storage Architecture & Setup

The payment gateway needs to store the information about all the ongoing, completed, and rejected payment attempts, for archival and inspection purposes.

For the scope of this task, we will use SQLite - it is small, simple to understand, and requires no additional services to deploy (trade-off is performance of local writes vs full DB server, and resilience, but for the challenge, I will prioritise simplicity).  
Furthermore, we avoid pulling the entire ORM as our data model is small and well-defined - just basic SQLite connection and direct SQL statements.

## Contents

Following data needs to be persisted:

* Payment ID:  
  Primary key, by which the payment details will be retrieved later on; 16 bytes which will be translated to a UUID.
* Idempotency key:  
  Provided with the payment request as requirement, random string of up to 32 characters; if the payment request matches another one by the key _and_ the hash, then we can skip calling the bank and return the results of the previous attempt; if the key matches, but not the hash, we throw conflict error.
* Request hash:  
  Salted hash generated from key information about transaction; to be used when comparing the payments and making sure the same payment is not repeated
* Time of request:  
  Notes when the payment request has been made, for archival purposes, and in case we need to check if the same request without proper idempotency key has been repeated.
* Status:  
  Indicates the result of the payment; can be authorized, declined, or null (which indicates pending requests).
* Card suffix:  
  Last four digits of the card used to make the payment.
* Expiry month/year:  
  Two fields representing the expiry of the card used to make the payment.
* Currency:  
  [ISO 4217](https://en.wikipedia.org/wiki/ISO_4217) code for the currency selected for the payment.
* Amount:  
  Total amount paid, in minor currency (of note, we assume the minor currency to be to 2 decimal places, considering alternative numbers is out of scope for this challenge)

### Hashing

The hash should be generated using the following components of the incoming request:
* Full card number
* Expiry
* CVV
* Currency and amount

These components are concatenated, and the SHA256 hash is generated of the resulting string.  
In the initial scope, all hashes are salted with fixed string; going forward, merchant ID or similar could be added to the fixed string to improve salting.