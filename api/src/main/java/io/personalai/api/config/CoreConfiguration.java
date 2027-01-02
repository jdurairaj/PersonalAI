package io.personalai.api.config;

import io.personalai.core.exception.ModelUnavailableException;
import io.personalai.core.port.Embedder;
import io.personalai.core.port.FactExtractor;
import io.personalai.core.port.FactJudge;
import io.personalai.core.port.LanguageModel;
import io.personalai.core.port.MemoryRepository;
import io.personalai.core.port.UserKeyRepository;
import io.personalai.core.service.AskService;
import io.personalai.core.service.ClassificationService;
import io.personalai.core.service.ExtractionService;
import io.personalai.core.service.HybridRanker;
import io.personalai.core.service.MemoryService;
import io.personalai.core.service.VaultService;
import io.personalai.models.SpringAiEmbedder;
import io.personalai.models.SpringAiFactExtractor;
import io.personalai.models.SpringAiFactJudge;
import io.personalai.models.SpringAiLanguageModel;
import io.personalai.security.Argon2Kdf;
import io.personalai.security.TinkKeyVault;
import io.personalai.storage.JdbcMemoryRepository;
import io.personalai.storage.JdbcUserKeyRepository;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.ZoneId;

/** Wires the framework-free core to its Spring adapters. */
@Configuration(proxyBeanMethods = false)
public class CoreConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock clock(@Value("${personalai.time-zone:UTC}") String timeZone) {
        return Clock.system(ZoneId.of(timeZone));   // the user's zone decides what "today" is in prompts
    }

    @Bean
    @ConditionalOnMissingBean
    Embedder embedder(EmbeddingModel embeddingModel, PersonalAiProperties props) {
        return new SpringAiEmbedder(embeddingModel, props.embedding().dimensions());
    }

    /** The configured chat model, or one that reports "not configured" when chat is turned off. */
    @Bean
    @ConditionalOnMissingBean
    LanguageModel languageModel(ObjectProvider<ChatModel> chatModel) {
        ChatModel model = chatModel.getIfAvailable();
        if (model == null) {
            return (system, user) -> {
                throw new ModelUnavailableException(
                        "No chat model is configured. Set spring.ai.model.chat=ollama and PERSONALAI_CHAT_MODEL.");
            };
        }
        return new SpringAiLanguageModel(model);
    }

    /** Fact extraction with the configured chat model, or one that reports "not configured". */
    @Bean
    @ConditionalOnMissingBean
    FactExtractor factExtractor(ObjectProvider<ChatModel> chatModel,
                                @Value("${spring.ai.ollama.chat.model:}") String modelName) {
        ChatModel model = chatModel.getIfAvailable();
        if (model == null) {
            return (instructions, text) -> {
                throw new ModelUnavailableException(
                        "No chat model is configured. Set spring.ai.model.chat=ollama and PERSONALAI_CHAT_MODEL.");
            };
        }
        return new SpringAiFactExtractor(model, modelName);
    }

    /** Fact comparison with the configured chat model, or one that reports "not configured". */
    @Bean
    @ConditionalOnMissingBean
    FactJudge factJudge(ObjectProvider<ChatModel> chatModel,
                        @Value("${spring.ai.ollama.chat.model:}") String modelName) {
        ChatModel model = chatModel.getIfAvailable();
        if (model == null) {
            return (instructions, prompt) -> {
                throw new ModelUnavailableException(
                        "No chat model is configured. Set spring.ai.model.chat=ollama and PERSONALAI_CHAT_MODEL.");
            };
        }
        return new SpringAiFactJudge(model, modelName);
    }

    @Bean
    ClassificationService classificationService(ExtractionService extraction, MemoryService memories,
                                                FactJudge judge, PersonalAiProperties props) {
        return new ClassificationService(extraction, memories, judge, props.memory().classifyMinSimilarity());
    }

    @Bean
    ExtractionService extractionService(FactExtractor extractor, Clock clock) {
        return new ExtractionService(extractor, clock);
    }

    @Bean
    MemoryRepository memoryRepository(JdbcClient jdbcClient, PersonalAiProperties props) {
        boolean indexPlaintext = props.security().mode() == PersonalAiProperties.SecurityMode.STANDARD;
        return new JdbcMemoryRepository(jdbcClient, indexPlaintext);
    }

    @Bean
    UserKeyRepository userKeyRepository(JdbcClient jdbcClient) {
        return new JdbcUserKeyRepository(jdbcClient);
    }

    /** Both the key vault (unlock/lock) and the content cipher (encrypt/decrypt). */
    @Bean
    TinkKeyVault keyVault(UserKeyRepository keys, PersonalAiProperties props, Clock clock) {
        PersonalAiProperties.Kdf kdf = props.security().kdf();
        return new TinkKeyVault(keys, new Argon2Kdf(kdf.memoryKb(), kdf.iterations(), kdf.parallelism()),
                props.security().idleTimeout(), clock);
    }

    @Bean
    MemoryService memoryService(MemoryRepository repository, Embedder embedder, TinkKeyVault vault,
                                PersonalAiProperties props, Clock clock) {
        PersonalAiProperties.Memory m = props.memory();
        HybridRanker ranker = new HybridRanker(m.vectorWeight(), m.keywordWeight(), m.recencyWeight(),
                m.recencyHalfLifeDays());
        return new MemoryService(repository, embedder, vault, ranker, clock, (float) m.reviewThreshold());
    }

    @Bean
    AskService askService(MemoryService memories, LanguageModel model, PersonalAiProperties props, Clock clock) {
        return new AskService(memories, model, props.agent().name(), props.agent().persona(), clock);
    }

    @Bean
    VaultService vaultService(TinkKeyVault vault, MemoryRepository repository) {
        return new VaultService(vault, vault, repository);
    }
}
