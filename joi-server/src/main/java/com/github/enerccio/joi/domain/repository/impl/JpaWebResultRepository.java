package com.github.enerccio.joi.domain.repository.impl;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import com.github.enerccio.joi.domain.repository.WebResultRepository;
import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

import java.util.Date;
import java.util.List;

public class JpaWebResultRepository extends JpaExtendableRepository<WebResult> implements WebResultRepository {

    @Override
    protected Class<WebResult> getEntityClass() {
        return WebResult.class;
    }

    @Override
    public WebResult findNewest(Joi joi, WebResultKind kind, String cacheKey, Date since) throws Exception {
        List<WebResult> found = entityManager.createQuery("SELECT r FROM WebResult r WHERE r.deleted = false AND r.joi = :joi AND r.kind = :kind"
                        + " AND r.cacheKey = :key AND r.creation >= :since ORDER BY r.creation DESC, r.id DESC", WebResult.class)
                .setParameter("joi", joi).setParameter("kind", kind).setParameter("key", cacheKey).setParameter("since", since)
                .setMaxResults(1).getResultList();
        return found.isEmpty() ? null : found.getFirst();
    }

    @Override
    public WebResult findOf(Joi joi, Long id) throws Exception {
        List<WebResult> found = entityManager.createQuery("SELECT r FROM WebResult r WHERE r.deleted = false AND r.joi = :joi AND r.id = :id", WebResult.class)
                .setParameter("joi", joi).setParameter("id", id).getResultList();
        return found.isEmpty() ? null : found.getFirst();
    }

    @Override
    public List<WebResult> findLatest(Joi joi, int count) throws Exception {
        return entityManager.createQuery("SELECT r FROM WebResult r WHERE r.deleted = false AND r.joi = :joi ORDER BY r.creation DESC, r.id DESC", WebResult.class)
                .setParameter("joi", joi).setMaxResults(count).getResultList();
    }

    @Override
    public int deleteBefore(Joi joi, Date before) throws Exception {
        return entityManager.createQuery("DELETE FROM WebResult r WHERE r.joi = :joi AND r.creation < :before")
                .setParameter("joi", joi).setParameter("before", before).executeUpdate();
    }
}
