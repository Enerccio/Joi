package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.joi.domain.collections.WebResultKind;
import com.github.enerccio.joi.domain.model.impl.Joi;
import com.github.enerccio.joi.domain.model.impl.WebResult;
import com.github.enerccio.joi.domain.repository.WebResultRepository;
import com.github.enerccio.joi.domain.service.WebResultService;
import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WebResultServiceImpl extends ExtendableServiceImpl<WebResult, WebResultRepository> implements WebResultService {

    private static final Pattern REFERENCE = Pattern.compile("^\\s*r?(\\d{1,18})\\s*$", Pattern.CASE_INSENSITIVE);

    @Override
    @CommonTxReadOnly
    public WebResult fresh(Joi joi, WebResultKind kind, String cacheKey, int minutes) throws Exception {
        if (minutes <= 0 || cacheKey == null) {
            return null;
        }
        Date since = new Date(AppClock.now().getTime() - TimeUnit.MINUTES.toMillis(minutes));
        return getRepository().findNewest(joi, kind, cacheKey, since);
    }

    @Override
    @CommonTx
    public WebResult keep(Joi joi, WebResultKind kind, String cacheKey, String label, String content) throws Exception {
        getRepository().deleteBefore(joi, new Date(AppClock.now().getTime() - TimeUnit.DAYS.toMillis(KEPT_DAYS)));
        WebResult result = new WebResult();
        result.setJoi(joi);
        result.setKind(kind);
        result.setCacheKey(cacheKey);
        result.setLabel(StringUtils.abbreviate(label, 500));
        result.setContent(content);
        return save(result);
    }

    @Override
    @CommonTxReadOnly
    public WebResult byReference(Joi joi, String reference) throws Exception {
        Matcher matcher = reference == null ? null : REFERENCE.matcher(reference);
        if (matcher == null || !matcher.matches()) {
            return null;
        }
        return getRepository().findOf(joi, Long.parseLong(matcher.group(1)));
    }

    @Override
    @CommonTxReadOnly
    public List<WebResult> latest(Joi joi, int count) throws Exception {
        return getRepository().findLatest(joi, count);
    }
}
