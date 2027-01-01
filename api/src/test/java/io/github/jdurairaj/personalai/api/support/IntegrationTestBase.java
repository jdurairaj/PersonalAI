package io.github.jdurairaj.personalai.api.support;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.core.service.VaultService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Boots the full application against Postgres + pgvector.
 *
 * <p>By default a {@code pgvector/pgvector:pg16} Testcontainer is started (needs Docker). To use an
 * existing database instead, set {@code PERSONALAI_TEST_DB_URL} (plus {@code _USER} / {@code _PASSWORD}).
 * The embedding model is replaced with {@link HashingEmbeddingModel} and the chat model with
 * {@link ScriptedLanguageModel} / {@link ScriptedFactExtractor}, so Ollama is not needed.
 *
 * <p>Before each test all memories are deleted, the vault is reset and set up with
 * {@link #PASSPHRASE}, so tests start unlocked. Tests of the vault itself call {@link #resetVault()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.ai.model.embedding=none",
        "spring.ai.model.chat=none",
        "spring.ai.model.decision=none",
        "personalai.embedding.dimensions=" + IntegrationTestBase.DIMENSIONS,
        // cheap Argon2id so tests stay fast; production default is 64 MiB / 3 iterations
        "personalai.security.kdf.memory-kb=1024",
        "personalai.security.kdf.iterations=1"
})
@Import(IntegrationTestBase.TestModels.class)
public abstract class IntegrationTestBase {

    public static final int DIMENSIONS = 256;
    public static final String PASSPHRASE = "correct horse battery staple";

    private static final String EXTERNAL_URL = System.getenv("PERSONALAI_TEST_DB_URL");
    private static PostgreSQLContainer postgres;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected VaultService vault;

    @Autowired
    protected PersonalAiProperties props;

    @Autowired
    protected ScriptedLanguageModel languageModel;

    @Autowired
    protected ScriptedFactExtractor factExtractor;

    @Autowired
    protected ScriptedFactJudge factJudge;

    @Autowired
    private WebApplicationContext context;

    @LocalServerPort
    protected int port;

    protected MockMvc mvc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null && !EXTERNAL_URL.isBlank()) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username", () -> env("PERSONALAI_TEST_DB_USER", "personalai"));
            registry.add("spring.datasource.password", () -> env("PERSONALAI_TEST_DB_PASSWORD", "personalai"));
            return;
        }
        synchronized (IntegrationTestBase.class) {
            if (postgres == null) {
                postgres = new PostgreSQLContainer(
                        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
                postgres.start();
            }
        }
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void resetData() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        languageModel.reset();
        factExtractor.reset();
        factJudge.reset();
        jdbc.sql("DELETE FROM memory_entities").update();
        jdbc.sql("DELETE FROM memories").update();
        jdbc.sql("DELETE FROM audit_log").update();
        resetVault();
        vault.initialize(props.localUserId(), PASSPHRASE.toCharArray());
    }

    /** Removes the user's key and locks, leaving the vault NOT_INITIALIZED. */
    protected void resetVault() {
        vault.lock(props.localUserId());
        jdbc.sql("UPDATE users SET wrapped_dek = NULL, kdf_salt = NULL, kdf_params = NULL WHERE id = :id")
                .param("id", props.localUserId())
                .update();
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class TestModels {
        @Bean
        EmbeddingModel embeddingModel() {
            return new HashingEmbeddingModel(DIMENSIONS);
        }

        /** Primary, so it wins over the "not configured" model the app creates when chat is off. */
        @Bean
        @Primary
        ScriptedLanguageModel scriptedLanguageModel() {
            return new ScriptedLanguageModel();
        }

        @Bean
        @Primary
        ScriptedFactExtractor scriptedFactExtractor() {
            return new ScriptedFactExtractor();
        }

        @Bean
        @Primary
        ScriptedFactJudge scriptedFactJudge() {
            return new ScriptedFactJudge();
        }
    }
}
