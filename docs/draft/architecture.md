# Architectural Concerns

The payment gateway needs to account for the following principles:

* Clear communication:  
  Any validation or connection errors thrown when completing a request, or responding, should be communicated clearly in the response given back to the client; plain English for the description, and some form of easily-identifiable error code (the former for debugging adn development, the latter for automatic error processing by the client).
* Idempotency:  
  Requests made for sensitive operations, like actual payments, need to be able to handle connectivity issues, and avoid performing the same operation multiple times.
* Data security:  
  Sensitive information (debit/credit card numbers) should not be stored in a way that allows it to be read out in any way later (last four digits are allowed for visual identification); information in requests can be securely hashed, for purpose of comparison.
