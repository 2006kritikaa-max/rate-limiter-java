# rate-limiter-java

A thread-safe rate limiter in Java using the token bucket algorithm

## How it works

- Each user gets their own bucket of tokens
- Every request uses 1 token. If the bucket is empty, the request is rejected
- Tokens refill over time at a fixed rate, up to the bucket capacity
- A ConcurrentHashMap stores one bucket per user
- synchronized makes it thread-safe, so two requests at the same time cannot use the same token
