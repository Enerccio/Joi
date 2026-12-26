package com.github.enerccio.joi.domain.persona;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Every prompt template of the application: the core's ({@link JoiPromptField}) and those of each {@link PromptFieldContributor}. */
public class PromptFields implements SmartInitializingSingleton {

    @Autowired
    private ObjectProvider<PromptFieldContributor> contributors;

    /** Two with one number would change places from start to start, two with one name write over each other: the server does not start with them. */
    @Override
    public void afterSingletonsInstantiated() {
        Map<Object, PromptField> taken = new HashMap<>();
        for (PromptField field : all()) {
            for (Object key : List.of(field.order(), field.templateName())) {
                PromptField other = taken.putIfAbsent(key, field);
                if (other != null) {
                    throw new IllegalStateException("Two prompt templates have the order or name " + key + ": " + other + " and " + field);
                }
            }
        }
    }

    /** All of them, by {@link PromptField#order()}. */
    public List<PromptField> all() {
        return Stream.concat(Arrays.stream(JoiPromptField.values()), contributors.stream().flatMap(bean -> bean.promptFields().stream()))
                .sorted(Comparator.comparingInt(PromptField::order)).toList();
    }
}
