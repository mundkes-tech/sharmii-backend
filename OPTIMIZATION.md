# Optimization Report

## Before

| Scenario | Metric | Before |
| --- | --- | --- |
| `GET /orders` as `ADMIN` (20 orders, 20 customers, 20 agents, page size 20) | Hibernate prepared SQL statements | 42 |
| `GET /orders` as `AGENT` (20 assigned orders, 20 customers, page size 20) | Hibernate prepared SQL statements | 23 |
| 10 identical location pings for 1 `ASSIGNED` order | MongoDB `location_pings` writes | 10 |

## After

| Scenario | Metric | Before | After | Improvement |
| --- | --- | --- | --- | --- |
| `GET /orders` as `ADMIN` (20 orders, 20 customers, 20 agents, page size 20) | Hibernate prepared SQL statements | 42 | 2 | -95.2% (40 fewer queries) |
| `GET /orders` as `AGENT` (20 assigned orders, 20 customers, page size 20) | Hibernate prepared SQL statements | 23 | 2 | -91.3% (21 fewer queries) |
| 10 identical location pings for 1 `ASSIGNED` order | MongoDB `location_pings` writes | 10 | 1 | -90.0% (9 fewer writes) |

## Optimization Details

### 1. Eliminating N+1 Queries with `@EntityGraph`
- **Problem:** `Order` keeps `customer` and `agent` as `LAZY` `@ManyToOne` associations. When `GET /orders` or `GET /orders/{id}` mapped entities to `OrderResponse` (reading `customerName` and `agentName`), Hibernate issued one extra `SELECT` statement per distinct `User` proxy on top of the page and count queries (`42` SQL statements for 20 admin orders, `23` for 20 agent orders).
- **Change:** Added `@EntityGraph(attributePaths = {"customer", "agent"})` to the repository fetch methods while keeping the associations `LAZY` on `Order`. Because `customer` and `agent` are to-one relationships, Hibernate uses SQL `LEFT JOIN`s and keeps `LIMIT`/`OFFSET` pagination in the database, cutting each list request down to 2 SQL statements (1 joined page query + 1 count query).
- **Where:** [OrderRepository.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/repository/OrderRepository.java) (`findByCustomerId`, `findByAgentId`, `findAll(Pageable)`, and `findById(Long)`), consumed by [OrderService.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/service/OrderService.java) (`getOrders`, `getOrderById`, `assignOrder`, `updateStatus`).

### 2. Skipping Redundant Location Writes with Bounded Caching & Haversine Distance
- **Problem:** Agents publish location pings every few seconds even while stopped at traffic lights or waiting at pickup/drop-off, writing identical or near-identical documents to MongoDB on every frame.
- **Change:** Added a bounded LRU `Collections.synchronizedMap(new LinkedHashMap<>(..., true))` (capped at `10,000` entries via `removeEldestEntry`) to track each order's last persisted coordinates. Before writing to MongoDB, `LocationService` computes the Haversine distance against the cached point and skips the MongoDB write if the agent moved `<= app.tracking.min-move-meters` (default `5` meters), while still broadcasting the live `LocationUpdate` over STOMP to subscribers.
- **Where:** [LocationService.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/service/LocationService.java) (`processLocationPing`, `persistIfMoved`, `shouldSavePing`, `haversineMeters`) and [TrackingProperties.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/config/TrackingProperties.java) (`effectiveMinMoveMeters`).

### 3. Indexes and Pagination Verification
- **Problem:** Missing database indexes or unbounded list endpoints cause sequential table/collection scans and excessive memory usage under load.
- **Change:** Verified all required indexes are in place—`orders(customer_id)`, `orders(agent_id)`, and `orders(status)` on PostgreSQL; the unique `stripe_session_id` index on `payments`; and the MongoDB compound index `{ orderId: 1, recordedAt: -1 }` plus the `{ recordedAt: 1 }` TTL index—and confirmed every list endpoint (`GET /orders`, `GET /admin/agents`) uses `PageResponse<T>` with page size capped at `50` and a sorted-field whitelist.
- **Where:** [Order.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/entity/Order.java), [Payment.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/entity/Payment.java), [MongoIndexConfig.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/config/MongoIndexConfig.java) (`ensureLocationPingIndexes`), and [OrderService.java](file:///d:/Mohil/FSJ/Spring%20Applications/shramii-backend/src/main/java/com/shramii/service/OrderService.java) (`getOrders`, `getAgents`, `sanitizePageable`).
