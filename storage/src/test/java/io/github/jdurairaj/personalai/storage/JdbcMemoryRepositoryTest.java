package io.github.jdurairaj.personalai.storage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcMemoryRepositoryTest {

    @Test
    void formatsPgvectorLiteral() {
        assertThat(JdbcMemoryRepository.toVectorLiteral(new float[]{0.5f, -1f, 2.25f}))
                .isEqualTo("[0.5,-1.0,2.25]");
        assertThat(JdbcMemoryRepository.toVectorLiteral(new float[]{})).isEqualTo("[]");
    }

    @Test
    void rejectsNonFiniteValues() {
        assertThatThrownBy(() -> JdbcMemoryRepository.toVectorLiteral(new float[]{1f, Float.NaN}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
