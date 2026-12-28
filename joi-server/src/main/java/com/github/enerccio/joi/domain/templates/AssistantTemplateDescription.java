package com.github.enerccio.joi.domain.templates;

import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.llm.commons.domain.traits.TemplateDescriptionSource;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The description of a variable of a template of the assistant, a {@link A_L} key (those with a key of the core have
 * {@link JoiTemplateDescription}), shown in the hints next to a prompt field (see
 * {@link TemplateDescriptionSource}).
 */
@TemplateDescriptionSource
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface AssistantTemplateDescription {

    A_L loc();
}
