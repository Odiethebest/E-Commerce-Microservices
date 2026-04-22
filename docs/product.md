# Product Overview

## 1. Purpose

This document explains why the repository exists, what product problem it solves, and how the engineering model supports long term delivery.

## 2. Product Vision

Build a reliable commerce platform where product browsing, cart operations, payment authorization, and order fulfillment can evolve independently without breaking the end to end checkout experience.

## 3. Problem Statement

During traffic spikes, checkout quality depends on several services that must work together under partial failure. A single unstable dependency can cause failed orders, payment disputes, inventory mismatch, and customer trust loss. The platform therefore needs clear service boundaries, deterministic failure behavior, and strong automation for regression control.

## 4. Product Scope

### 4.1 In Scope

- Product service for item creation and retrieval
- Shopping cart service for cart lifecycle and checkout
- Credit card authorization service for payment decisioning
- RabbitMQ based order publishing and warehouse consumption
- Optional key value integration for cart snapshot and distributed consistency experiments
- Contract first API workflow with generated client SDK
- CI quality gates for build, test, lint, compose validation, and integration checks

### 4.2 Out of Scope

- Frontend application implementation
- Full production identity and access management design
- Multi region disaster recovery topology

## 5. Why Distributed Microservices

A distributed microservice architecture splits platform capabilities into focused services that can be deployed and scaled independently. This gives faster iteration and clearer ownership, but also introduces network uncertainty and consistency challenges.

To make this model operationally safe, the repository enforces engineering controls:

- Explicit API contracts
- Bounded timeout and retry policies
- Idempotent checkout behavior
- Deterministic error mapping
- Verified message publish and consume flow
- Automated integration and smoke testing

## 6. Product Architecture in Business Terms

The business flow is straightforward:

1. A user creates a cart and adds items.
2. The cart service requests payment authorization.
3. On success, the cart service publishes an order event.
4. The warehouse consumer processes the event for fulfillment.
5. Optional cart snapshot data can be stored in the distributed key value path.

This design isolates responsibilities while keeping the checkout journey coherent and observable.

## 7. Reliability and Quality Standards

The platform is engineered to produce predictable outcomes under failure:

- External dependency calls use explicit timeout and retry boundaries.
- Checkout uses idempotent processing to avoid duplicate order effects.
- Messaging behavior is validated through integration tests.
- Optional storage degradation does not block core checkout behavior.
- Continuous integration gates protect against format, lint, and behavior regressions.

## 8. Success Criteria

The repository is considered product ready when:

- Core checkout behavior is deterministic.
- Failure modes are documented and testable.
- Infrastructure and runtime validation are reproducible by command.
- New features can be added without structural cleanup work.

## 9. Repository Lineage and References

This repository consolidates lessons from earlier engineering stages and turns them into a maintainable product foundation.

Assignment 2  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment2

Assignment 3  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment3

Assignment 4  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment4

The current codebase is a deliberate consolidation for long term development, not a temporary integration snapshot.
