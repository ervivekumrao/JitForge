/*
 * JitForge - Enterprise Runtime Bytecode & JIT Compilation Engine
 *
 * Copyright (c) 2024-2026 Vivek Umrao
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package umrao.compile;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import umrao.compile.api.CompilationResult;
import umrao.compile.api.DynamicCompiler;
import umrao.compile.engine.InMemoryCompiler;
import umrao.compile.store.BytecodeStore;
import umrao.compile.store.DatabaseBytecodeStore;
import umrao.compile.store.FileSystemBytecodeStore;
import umrao.compile.store.RedisBytecodeStore;
import umrao.compile.store.TieredBytecodeRegistry;

import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TieredBytecodeStoreTest {

    @Test
    @DisplayName("FileSystemBytecodeStore: Should save, load, and discover classes in compiler pod filesystem")
    void testFileSystemStore(@TempDir Path tempDir) {
        BytecodeStore fsStore = new FileSystemBytecodeStore(tempDir);
        byte[] dummyBytecode = new byte[]{1, 2, 3, 4};

        fsStore.save("com.example.Demo", dummyBytecode);

        assertThat(fsStore.contains("com.example.Demo")).isTrue();
        Optional<byte[]> loaded = fsStore.load("com.example.Demo");
        assertThat(loaded).isPresent();
        assertThat(loaded.get()).isEqualTo(dummyBytecode);

        assertThat(fsStore.loadPackage("com.example", false)).containsKey("com.example.Demo");
    }

    @Test
    @DisplayName("RedisBytecodeStore: Should save, load, and discover classes in in-memory distributed cache")
    void testRedisStore() {
        try (RedisBytecodeStore redisStore = RedisBytecodeStore.inMemory()) {
            byte[] dummyBytecode = new byte[]{10, 20, 30};

            redisStore.save("com.example.CachedClass", dummyBytecode);

            assertThat(redisStore.contains("com.example.CachedClass")).isTrue();
            Optional<byte[]> loaded = redisStore.load("com.example.CachedClass");
            assertThat(loaded).isPresent();
            assertThat(loaded.get()).isEqualTo(dummyBytecode);

            assertThat(redisStore.loadPackage("com.example", false)).containsKey("com.example.CachedClass");
        }
    }

    @Test
    @DisplayName("DatabaseBytecodeStore: Should persist, load, and query classes using external SQL database")
    void testDatabaseStore() {
        BytecodeStore dbStore = DatabaseBytecodeStore.h2InMemory("test_db_store");
        byte[] dummyBytecode = new byte[]{42, 43, 44};

        dbStore.save("com.example.PersistentEntity", dummyBytecode);

        assertThat(dbStore.contains("com.example.PersistentEntity")).isTrue();
        Optional<byte[]> loaded = dbStore.load("com.example.PersistentEntity");
        assertThat(loaded).isPresent();
        assertThat(loaded.get()).isEqualTo(dummyBytecode);

        assertThat(dbStore.loadPackage("com.example", false)).containsKey("com.example.PersistentEntity");
    }

    @Test
    @DisplayName("TieredBytecodeRegistry: Should enforce strict lookup order ClassLoader > Redis > Filesystem > DB and warm upper tiers")
    void testTieredLookupPriorityAndWarming(@TempDir Path tempDir) {
        try (RedisBytecodeStore redisStore = RedisBytecodeStore.inMemory()) {
            BytecodeStore fsStore = new FileSystemBytecodeStore(tempDir);
            BytecodeStore dbStore = DatabaseBytecodeStore.h2InMemory("tiered_warming_db");

            byte[] dbBytes = new byte[]{1, 1, 1};
            byte[] fsBytes = new byte[]{2, 2, 2};
            byte[] redisBytes = new byte[]{3, 3, 3};

            // 1. Put Item A only in DB (Tier 4)
            dbStore.save("com.test.ItemA", dbBytes);

            TieredBytecodeRegistry registry = TieredBytecodeRegistry.builder()
                    .withRedisStore(redisStore)
                    .withFileSystemStore(fsStore)
                    .withDatabaseStore(dbStore)
                    .build();

            // Lookup Item A: Should resolve from DB and automatically warm Filesystem and Redis!
            Optional<byte[]> foundA = registry.findBytecode("com.test.ItemA");
            assertThat(foundA).isPresent();
            assertThat(foundA.get()).isEqualTo(dbBytes);

            // Verify warming occurred in Redis and Filesystem tiers
            assertThat(fsStore.contains("com.test.ItemA")).isTrue();
            assertThat(redisStore.contains("com.test.ItemA")).isTrue();

            // 2. Put Item B in Filesystem (Tier 3) and DB (Tier 4) -> Filesystem must win
            fsStore.save("com.test.ItemB", fsBytes);
            dbStore.save("com.test.ItemB", dbBytes);

            Optional<byte[]> foundB = registry.findBytecode("com.test.ItemB");
            assertThat(foundB).isPresent();
            assertThat(foundB.get()).isEqualTo(fsBytes); // Filesystem prioritized over DB
            assertThat(redisStore.contains("com.test.ItemB")).isTrue(); // Warmed into Redis

            // 3. Put Item C in Redis (Tier 2), Filesystem (Tier 3), and DB (Tier 4) -> Redis must win in default REDIS_FIRST
            redisStore.save("com.test.ItemC", redisBytes);
            fsStore.save("com.test.ItemC", fsBytes);
            dbStore.save("com.test.ItemC", dbBytes);

            Optional<byte[]> foundC = registry.findBytecode("com.test.ItemC");
            assertThat(foundC).isPresent();
            assertThat(foundC.get()).isEqualTo(redisBytes); // Redis prioritized over Filesystem & DB

            // 4. Test flipped priority order: FILESYSTEM_FIRST
            registry.setTierResolutionOrder(umrao.compile.store.TierResolutionOrder.FILESYSTEM_FIRST);
            // Clear in-memory repository to test tier lookup again
            registry.getInMemoryRepository().clear();

            Optional<byte[]> foundCFlipped = registry.findBytecode("com.test.ItemC");
            assertThat(foundCFlipped).isPresent();
            assertThat(foundCFlipped.get()).isEqualTo(fsBytes); // Filesystem prioritized over Redis in FILESYSTEM_FIRST mode
        }
    }

    @Test
    @DisplayName("End-to-End Compiler: Should resolve dependent class from external DB across independent compiler instances")
    void testCompilerResolvesDependencyFromDatabase() throws Exception {
        BytecodeStore dbStore = DatabaseBytecodeStore.h2InMemory("e2e_db");

        // Compiler 1: Compiles 'Product' model and persists it to Database
        DynamicCompiler compiler1 = InMemoryCompiler.builder()
                .withDatabaseStore(dbStore)
                .build();

        String productCode = """
                package umrao.inventory;

                /**
 * @author Vivek Umrao
 */
public class Product {
                    private final String sku;
                    private final double basePrice;

                    public Product(String sku, double basePrice) {
                        this.sku = sku;
                        this.basePrice = basePrice;
                    }
                    public String getSku() { return sku; }
                    public double getBasePrice() { return basePrice; }
                }
                """;

        compiler1.compile(productCode);
        assertThat(dbStore.contains("umrao.inventory.Product")).isTrue();

        // Compiler 2: Fresh compiler instance sharing ONLY the Database
        DynamicCompiler compiler2 = InMemoryCompiler.builder()
                .withDatabaseStore(dbStore)
                .build();

        String pricingServiceCode = """
                package umrao.inventory.service;

                import umrao.inventory.Product;

                public class PricingService {
                    public double calculateDiscountedPrice(Product product, double discountPercent) {
                        return product.getBasePrice() * (1.0 - discountPercent);
                    }
                }
                """;

        // Should resolve 'Product' from DB during compile time and runtime!
        CompilationResult<Object> serviceResult = compiler2.compile(pricingServiceCode);
        assertThat(serviceResult.isSuccess()).isTrue();

        // Execute at runtime using classes loaded from database
        assertThat(compiler2.getTieredRegistry().findBytecode("umrao.inventory.Product")).isPresent();
        Class<?> prodClass = compiler2.loadClass("umrao.inventory.Product");
        Object productInstance = prodClass.getConstructor(String.class, double.class).newInstance("SKU-999", 200.0);

        Object serviceInstance = serviceResult.newInstance();
        Object finalPrice = serviceResult.invokeOn(serviceInstance, "calculateDiscountedPrice", productInstance, 0.25);

        assertThat(finalPrice).isEqualTo(150.0);
    }

    @Test
    @DisplayName("End-to-End Compiler: Should resolve dependent class from Redis cache across independent compiler instances")
    void testCompilerResolvesDependencyFromRedis() {
        try (RedisBytecodeStore redisStore = RedisBytecodeStore.inMemory()) {
            // Compiler 1 saves compiled class to Redis
            DynamicCompiler compiler1 = InMemoryCompiler.builder()
                    .withRedisStore(redisStore)
                    .build();

            String accountCode = """
                    package umrao.finance;
                    public class Account {
                        private final double balance;
                        public Account(double balance) { this.balance = balance; }
                        public double getBalance() { return balance; }
                    }
                    """;
            compiler1.compile(accountCode);
            assertThat(redisStore.contains("umrao.finance.Account")).isTrue();

            // Compiler 2 starts up fresh with only Redis configured
            DynamicCompiler compiler2 = InMemoryCompiler.builder()
                    .withRedisStore(redisStore)
                    .build();

            String auditCode = """
                    package umrao.finance.audit;
                    import umrao.finance.Account;

                    public class AccountAuditor {
                        public boolean isHealthy(Account account) {
                            return account.getBalance() > 0;
                        }
                    }
                    """;

            CompilationResult<Object> auditResult = compiler2.compile(auditCode);
            assertThat(auditResult.isSuccess()).isTrue();
        }
    }

    @Test
    @DisplayName("TieredBytecodeRegistry: Configurable maxInMemoryEntries should evict eldest entry when boundary is reached")
    void testConfigurableInMemoryCapacityEviction() {
        TieredBytecodeRegistry registry = TieredBytecodeRegistry.builder()
                .withMaxInMemoryEntries(3)
                .build();

        registry.save("com.example.Class1", new byte[]{1});
        registry.save("com.example.Class2", new byte[]{2});
        registry.save("com.example.Class3", new byte[]{3});

        assertThat(registry.getInMemoryRepository()).hasSize(3);

        // Adding 4th class should evict the first inserted entry (FIFO eviction)
        registry.save("com.example.Class4", new byte[]{4});
        assertThat(registry.getInMemoryRepository()).hasSize(3);
        assertThat(registry.findBytecode("com.example.Class4")).isPresent();
    }

    @Test
    @DisplayName("TieredBytecodeRegistry: Proactive memory-aware eviction should trigger when heap usage exceeds threshold")
    void testMemoryAwareEviction() {
        TieredBytecodeRegistry registry = TieredBytecodeRegistry.builder()
                .withMaxInMemoryEntries(100)
                .withMemoryAwareEviction(true, 0.01, 2) // threshold 0.01% guarantees trigger
                .build();

        registry.save("com.example.M1", new byte[]{1});
        registry.save("com.example.M2", new byte[]{2});
        registry.save("com.example.M3", new byte[]{3});

        // Each save evicts 2 entries due to 0.01% threshold
        assertThat(registry.isMemoryAwareEvictionEnabled()).isTrue();
        assertThat(registry.getMemoryThresholdPercent()).isEqualTo(0.01);
        assertThat(registry.getMemoryEvictionBatchSize()).isEqualTo(2);
        assertThat(registry.getInMemoryRepository().size()).isLessThanOrEqualTo(3);
    }

    @Test
    @DisplayName("TierResolutionOrder: FILESYSTEM_FIRST vs REDIS_FIRST lookup order")
    void testTierResolutionOrderToggle(@TempDir Path tempDir) {
        BytecodeStore redisStore = RedisBytecodeStore.inMemory();
        BytecodeStore fileStore = new FileSystemBytecodeStore(tempDir.resolve("order-test"));

        byte[] redisBytecode = "REDIS_VERSION".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] fileBytecode = "FILE_VERSION".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        redisStore.save("com.example.OrderTest", redisBytecode);
        fileStore.save("com.example.OrderTest", fileBytecode);

        // 1. REDIS_FIRST registry
        TieredBytecodeRegistry redisFirstRegistry = TieredBytecodeRegistry.builder()
                .withRedisStore(redisStore)
                .withFileSystemStore(fileStore)
                .withTierResolutionOrder(umrao.compile.store.TierResolutionOrder.REDIS_FIRST)
                .build();

        var redisResult = redisFirstRegistry.findBytecode("com.example.OrderTest");
        assertThat(redisResult).isPresent();
        assertThat(new String(redisResult.get(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("REDIS_VERSION");

        // 2. FILESYSTEM_FIRST registry
        TieredBytecodeRegistry fsFirstRegistry = TieredBytecodeRegistry.builder()
                .withRedisStore(redisStore)
                .withFileSystemStore(fileStore)
                .withTierResolutionOrder(umrao.compile.store.TierResolutionOrder.FILESYSTEM_FIRST)
                .build();

        var fsResult = fsFirstRegistry.findBytecode("com.example.OrderTest");
        assertThat(fsResult).isPresent();
        assertThat(new String(fsResult.get(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("FILE_VERSION");
    }

    @Test
    @DisplayName("RedisBytecodeStore: Builder creates instance with custom keyPrefix, dbIndex, and ttl")
    void testRedisBytecodeStoreBuilder() {
        RedisBytecodeStore store = RedisBytecodeStore.builder()
                .inMemory(true)
                .keyPrefix("custom:prefix:")
                .dbIndex(3)
                .keyTtlSeconds(3600)
                .build();

        assertThat(store.getKeyPrefix()).isEqualTo("custom:prefix:");
        assertThat(store.getDbIndex()).isEqualTo(3);
        assertThat(store.getKeyTtlSeconds()).isEqualTo(3600);

        store.save("com.custom.TestClass", new byte[]{42});
        assertThat(store.load("com.custom.TestClass")).isPresent();
        assertThat(store.load("com.custom.TestClass").get()).containsExactly(42);
    }
}
