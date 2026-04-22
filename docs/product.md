# Why This Repository Exists

Picture a real shopping surge on a busy evening. Thousands of users browse products, add items to carts, submit payment, and expect shipment updates without delay. For the customer, that journey feels simple. For the platform, it is a tightly coupled chain of business events where one weak link can trigger failed orders, payment disputes, inventory drift, and loss of trust.

This repository was built from a product perspective to solve that exact problem. It does not exist to showcase isolated technologies. It exists to make the checkout path reliable as traffic grows, dependencies multiply, and failure scenarios become more complex. The goal is to keep the system scalable, observable, recoverable, and maintainable over time.

Product service, cart service, payment authorization, message delivery, warehouse consumption, and optional key value persistence are organized around one business flow. Each service owns a clear responsibility and collaborates through explicit contracts. The emphasis is not on quick demos. The emphasis is deterministic behavior under stress. Timeout boundaries, retry limits, checkout idempotency, publish consume verification, graceful fallback, integration tests, and CI quality gates all protect one outcome. Every customer checkout should produce a consistent and explainable result.

# What Distributed Microservices Mean

Distributed microservices break a large system into focused services that can be deployed, scaled, and evolved independently. These services communicate over the network to complete end to end business workflows. The advantage is organizational and technical agility. Teams can improve one capability without forcing a full system release.

This model also introduces real engineering challenges. Call chains become longer, network faults become part of normal operation, consistency requires explicit design, and failures can propagate quickly if boundaries are weak. That is why microservices are not just a code layout choice. They are an engineering discipline. API contracts must be clear. Timeouts and retries must be bounded. State transitions must be traceable. Message paths must be verifiable. Error mapping must stay consistent. Automated checks must guard critical flows. The value of this repository is that these principles are implemented in code, tests, and operational runbooks.

# From Assignments to a Product Grade Foundation

This codebase also captures a clear evolution path. It started with targeted experiments, then expanded into service integration, and finally matured into distributed storage and operational hardening.

Assignment 2  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment2

Assignment 3  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment3

Assignment 4  
https://github.khoury.northeastern.edu/odieyangkhoury/cs6650-assignment4

The current repository is not a simple merge of historical work. It is a deliberate consolidation for long term development. Lessons learned were converted into executable standards so future features can ship on a stable engineering base.
