package de.jeanlucmakiola.floret.di

import com.google.common.truth.Truth.assertThat
import dagger.Module
import org.junit.jupiter.api.Test
import java.lang.annotation.Retention
import java.lang.annotation.RetentionPolicy
import javax.inject.Qualifier

/**
 * The DI vocabulary itself: an annotation only works as a Dagger qualifier if it
 * carries `@Qualifier` and survives into the class file.
 */
class QualifiersTest {

    private val qualifiers = listOf(
        IoDispatcher::class.java,
        DefaultDispatcher::class.java,
        ApplicationScope::class.java,
    )

    @Test
    fun `IoDispatcher is a qualifier`() {
        val annotation = IoDispatcher::class.java

        val isQualifier = annotation.isAnnotationPresent(Qualifier::class.java)

        assertThat(isQualifier).isTrue()
    }

    @Test
    fun `DefaultDispatcher is a qualifier`() {
        val annotation = DefaultDispatcher::class.java

        val isQualifier = annotation.isAnnotationPresent(Qualifier::class.java)

        assertThat(isQualifier).isTrue()
    }

    @Test
    fun `ApplicationScope is a qualifier`() {
        val annotation = ApplicationScope::class.java

        val isQualifier = annotation.isAnnotationPresent(Qualifier::class.java)

        assertThat(isQualifier).isTrue()
    }

    @Test
    fun `every qualifier is retained in the class file`() {
        val retentions = qualifiers.map { it.getAnnotation(Retention::class.java)?.value }

        assertThat(retentions).containsExactly(
            RetentionPolicy.CLASS,
            RetentionPolicy.CLASS,
            RetentionPolicy.CLASS,
        )
    }

    @Test
    fun `CoroutinesModule is a Dagger module`() {
        val module = CoroutinesModule::class.java

        val isModule = module.isAnnotationPresent(Module::class.java)

        assertThat(isModule).isTrue()
    }
}
