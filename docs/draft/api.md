# API Design

The payment gateway should operate as an HTTP API, exposing one endpoint over GET and POST methods; additionally, there will exist an extra endpoint that provides health check information about the gateway.

* The assumed data format for everything is JSON, both as request and response payloads.
* Merchant authentication is out of scope for now, assume that any request is authorised.
* Unsupported routes should get 404 Not Found response.
* Using any but the listed HTTP methods should result in 405 Method Not Allowed.
  * The exception to that is `HEAD` - it should use the `GET` path and skip the response content, but retain all the headers.
  * Of note, `OPTIONS` as part of CORS is not yet in scope and should not be accounted for.

## Making Payments

The POST method over the `/payment` path is used to make a request to the bank to pay the merchant on behalf of the client.

The POST method of the API should take in the information about the payment (which card to take it from, and for what amount), validate the input, and if successful, register the payment attempt in the storage and send it off to the acquiring bank.

* If the validation fails, a 400 error response should be returned with an explanation for the error, and nothing should be registered.
* If the validation is successful, proceed with the idempotency check (exact mechanics listed under "Idempotency" header). Only if there is no match for the request, persist its details and make the call to the acquiring bank.
* Wait for the bank's reply before returning response that lists the request as authorised or rejected; update the storage to reflect the new status when available.

## Looking up Payments

The GET method over the `/payment/{id}` parametric path is used to look up the state of the payment request made previously, by looking the entry up in the storage based on the provided ID, and responding with its information as per spec.

* ID should be validated against the UUID format, with 400 response if it's not matching
* If the entry is found with the matching ID, return its JSON under 200
* If the entry is not matched, standard 404 Not Found

## Health check

The `/health` endpoint should provide information about the status of the service, as per the 
[health check endpoint draft proposal](https://www.ietf.org/archive/id/draft-inadarei-api-health-check-06.txt). Following are the provisions for the initial scope:

* Fixed 200 response with single property of `status` with value of `pass`; returning the value itself is considered enough of a working service health check to begin with.
* GET and HEAD methods supported, everything else gets 405.