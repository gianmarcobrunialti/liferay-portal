/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.purge;

import com.liferay.cdn.configuration.CDNConfiguration;
import com.liferay.cdn.internal.cache.tag.CDNCacheTagBuilder;
import com.liferay.cdn.purge.CDNPurgeManager;
import com.liferay.cdn.template.CDNTemplate;
import com.liferay.cdn.template.CDNTemplateRegistry;
import com.liferay.info.item.InfoItemReference;
import com.liferay.layout.display.page.LayoutDisplayPageObjectProvider;
import com.liferay.layout.display.page.LayoutDisplayPageProvider;
import com.liferay.layout.display.page.LayoutDisplayPageProviderRegistry;
import com.liferay.osgi.service.tracker.collections.map.ServiceTrackerMap;
import com.liferay.osgi.service.tracker.collections.map.ServiceTrackerMapFactory;
import com.liferay.petra.function.UnsafeRunnable;
import com.liferay.petra.lang.CentralizedThreadLocal;
import com.liferay.petra.string.StringBundler;
import com.liferay.petra.string.StringPool;
import com.liferay.portal.configuration.module.configuration.ConfigurationProvider;
import com.liferay.portal.kernel.cache.thread.local.Lifecycle;
import com.liferay.portal.kernel.cache.thread.local.ThreadLocalCacheManager;
import com.liferay.portal.kernel.change.tracking.CTCollectionThreadLocal;
import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.language.Language;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.BaseModel;
import com.liferay.portal.kernel.model.Company;
import com.liferay.portal.kernel.model.Group;
import com.liferay.portal.kernel.model.Layout;
import com.liferay.portal.kernel.model.LayoutSet;
import com.liferay.portal.kernel.module.configuration.ConfigurationException;
import com.liferay.portal.kernel.service.CompanyLocalService;
import com.liferay.portal.kernel.service.GroupLocalService;
import com.liferay.portal.kernel.service.LayoutLocalService;
import com.liferay.portal.kernel.transaction.TransactionCallbackUtil;
import com.liferay.portal.kernel.util.Http;
import com.liferay.portal.kernel.util.ListUtil;
import com.liferay.portal.kernel.util.LocaleUtil;
import com.liferay.portal.kernel.util.NamedThreadFactory;
import com.liferay.portal.kernel.util.Portal;
import com.liferay.portal.kernel.util.PrefsProps;
import com.liferay.portal.kernel.util.PropsKeys;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.Validator;
import com.liferay.portal.security.key.secret.SecretResolverUtil;

import jakarta.servlet.http.HttpServletResponse;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.osgi.framework.BundleContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/**
 * @author Gianmarco Brunialti Masera
 */
@Component(service = CDNPurgeManager.class)
public class CDNPurgeManagerImpl implements CDNPurgeManager {

	@Override
	public boolean isEnabled(long companyId) {
		if (_cdnTemplateRegistry.fetchCDNTemplate(companyId) != null) {
			return true;
		}

		return false;
	}

	@Override
	public void purge(BaseModel<?> originalBaseModel, BaseModel<?> baseModel) {
		BaseModel<?> currentBaseModel = baseModel;

		if (currentBaseModel == null) {
			currentBaseModel = originalBaseModel;
		}

		if ((currentBaseModel == null) ||
			!CTCollectionThreadLocal.isProductionMode()) {

			return;
		}

		Class<?> modelClass = currentBaseModel.getModelClass();

		CDNPurgeCacheTagsContributor<BaseModel<?>>
			cdnPurgeCacheTagsContributor = _serviceTrackerMap.getService(
				modelClass.getName());

		if (cdnPurgeCacheTagsContributor == null) {
			return;
		}

		long companyId = cdnPurgeCacheTagsContributor.getCompanyId(
			currentBaseModel);

		if (_cdnTemplateRegistry.fetchCDNTemplate(companyId) == null) {
			return;
		}

		long groupId = cdnPurgeCacheTagsContributor.getGroupId(
			currentBaseModel);

		if (_isStagingGroup(groupId)) {
			return;
		}

		try {
			CDNConfiguration cdnConfiguration = _getCDNConfiguration(companyId);

			CDNCacheTagBuilder cdnCacheTagBuilder = new CDNCacheTagBuilder(
				cdnConfiguration.cacheTagNamespace());

			cdnPurgeCacheTagsContributor.contribute(
				cdnCacheTagBuilder, originalBaseModel, baseModel);

			Set<String> cacheTags = cdnCacheTagBuilder.build();

			Map<Long, Set<String>> friendlyURLsMap = Collections.emptyMap();
			Map<Long, Set<String>> virtualHostnamesMap = Collections.emptyMap();

			if (cdnConfiguration.purgeByURL()) {
				friendlyURLsMap = cdnCacheTagBuilder.getFriendlyURLsMap();
				virtualHostnamesMap =
					cdnCacheTagBuilder.getVirtualHostnamesMap();
			}

			if (cacheTags.isEmpty() && friendlyURLsMap.isEmpty()) {
				return;
			}

			_purge(
				cacheTags, companyId, friendlyURLsMap, groupId, false,
				virtualHostnamesMap);
		}
		catch (PortalException portalException) {
			_log.error(
				StringBundler.concat(
					"Unable to purge the CDN cache tags of ",
					currentBaseModel.getModelClassName(), " ",
					currentBaseModel.getPrimaryKeyObj()),
				portalException);
		}
	}

	@Override
	public void purgeAll(long companyId) {
		_purge(
			Collections.emptySet(), companyId, Collections.emptyMap(), 0, true,
			Collections.emptyMap());
	}

	@Override
	public void purgeCacheTags(long companyId, Collection<String> cacheTags) {
		if (cacheTags.isEmpty()) {
			return;
		}

		_purge(
			new LinkedHashSet<>(cacheTags), companyId, Collections.emptyMap(),
			0, false, Collections.emptyMap());
	}

	@Activate
	protected void activate(BundleContext bundleContext) {
		_scheduledExecutorService = Executors.newSingleThreadScheduledExecutor(
			new NamedThreadFactory(
				CDNPurgeManagerImpl.class.getName(), Thread.NORM_PRIORITY,
				CDNPurgeManagerImpl.class.getClassLoader()));

		_serviceTrackerMap =
			(ServiceTrackerMap
				<String, CDNPurgeCacheTagsContributor<BaseModel<?>>>)
					(ServiceTrackerMap)
						ServiceTrackerMapFactory.openSingleValueMap(
							bundleContext, CDNPurgeCacheTagsContributor.class,
							"model.class.name");
	}

	@Deactivate
	protected void deactivate() {
		_scheduledExecutorService.shutdownNow();

		_serviceTrackerMap.close();
	}

	private synchronized void _add(
		Set<String> cacheTags, long coalesceWindowMs, long companyId,
		Map<Long, Set<String>> friendlyURLsMap, long groupId, boolean purgeAll,
		Map<Long, Set<String>> virtualHostnamesMap) {

		Map<Long, Set<String>> cacheTagsMap = _cacheTagsMaps.get(companyId);

		if (cacheTagsMap == null) {
			cacheTagsMap = new LinkedHashMap<>();

			_cacheTagsMaps.put(companyId, cacheTagsMap);

			_schedule(coalesceWindowMs, () -> _flush(companyId));
		}

		_addAll(cacheTagsMap, Collections.singletonMap(groupId, cacheTags));
		_addAll(
			_friendlyURLsMaps.computeIfAbsent(
				companyId, key -> new HashMap<>()),
			friendlyURLsMap);
		_addAll(
			_virtualHostnamesMaps.computeIfAbsent(
				companyId, key -> new HashMap<>()),
			virtualHostnamesMap);

		if (purgeAll) {
			_purgeAllCompanyIds.add(companyId);
		}
	}

	private void _addAll(
		Map<Long, Set<String>> pendingMap, Map<Long, Set<String>> map) {

		for (Map.Entry<Long, Set<String>> entry : map.entrySet()) {
			Set<String> values = pendingMap.computeIfAbsent(
				entry.getKey(), key -> new LinkedHashSet<>());

			values.addAll(entry.getValue());
		}
	}

	private void _addLayoutURLs(
			long companyId, Layout layout, Set<String> urls,
			Map<Long, Set<String>> virtualHostnamesMap)
		throws PortalException {

		if (layout.isDraftLayout() || layout.isPrivateLayout() ||
			layout.isSystem()) {

			return;
		}

		_addURLs(
			companyId, layout.getGroupId(), layout.getFriendlyURLMap(),
			layout.getFriendlyURL(), urls, virtualHostnamesMap);

		if (layout.getPlid() == _layoutLocalService.getDefaultPlid(
				layout.getGroupId(), false)) {

			_addURLs(
				companyId, layout.getGroupId(), Collections.emptyMap(),
				StringPool.SLASH, urls, virtualHostnamesMap);
		}
	}

	private void _addURL(String portalURL, String path, Set<String> urls) {
		if ((path.length() > 1) && path.endsWith(StringPool.SLASH)) {
			path = path.substring(0, path.length() - 1);
		}

		urls.add(portalURL + path);
	}

	private void _addURLs(
			long companyId, long groupId, Map<Locale, String> paths,
			String defaultPath, Set<String> urls,
			Map<Long, Set<String>> virtualHostnamesMap)
		throws PortalException {

		Group group = _groupLocalService.fetchGroup(groupId);

		if (group == null) {
			return;
		}

		LayoutSet layoutSet = group.getPublicLayoutSet();

		if (layoutSet == null) {
			return;
		}

		Set<Locale> locales = _language.getAvailableLocales(groupId);

		Map<String, String> virtualHostnames = layoutSet.getVirtualHostnames();

		for (Map.Entry<String, String> entry : virtualHostnames.entrySet()) {
			_addURLs(
				defaultPath, locales, paths, _getPortalURL(entry.getKey()),
				StringPool.BLANK, urls,
				_getVirtualHostLocale(companyId, groupId, entry.getValue()));
		}

		for (String virtualHostname :
				virtualHostnamesMap.getOrDefault(
					groupId, Collections.emptySet())) {

			if (virtualHostnames.containsKey(virtualHostname)) {
				continue;
			}

			_addURLs(
				defaultPath, locales, paths, _getPortalURL(virtualHostname),
				StringPool.BLANK, urls, null);
		}

		if (!virtualHostnames.isEmpty()) {
			return;
		}

		Company company = _companyLocalService.getCompany(companyId);

		String portalURL = _getPortalURL(company.getVirtualHostname());

		_addURLs(
			defaultPath, locales, paths, portalURL,
			_portal.getPathFriendlyURLPublic() + group.getFriendlyURL(), urls,
			null);

		if (Validator.isNotNull(
				layoutSet.getCompanyFallbackVirtualHostname())) {

			_addURLs(
				defaultPath, locales, paths, portalURL, StringPool.BLANK, urls,
				null);
		}
	}

	private void _addURLs(
			String className, long classPK, long companyId, Set<Long> groupIds,
			Set<String> urls, Map<Long, Set<String>> virtualHostnamesMap)
		throws PortalException {

		if (className.equals(Layout.class.getName())) {
			Layout layout = _layoutLocalService.fetchLayout(classPK);

			if (layout == null) {
				return;
			}

			if (layout.isSystem() && !layout.isDraftLayout()) {
				groupIds.add(layout.getGroupId());

				return;
			}

			_addLayoutURLs(companyId, layout, urls, virtualHostnamesMap);

			return;
		}

		LayoutDisplayPageProvider<?> layoutDisplayPageProvider =
			_layoutDisplayPageProviderRegistry.
				getLayoutDisplayPageProviderByClassName(companyId, className);

		if (layoutDisplayPageProvider == null) {
			return;
		}

		LayoutDisplayPageObjectProvider<?> layoutDisplayPageObjectProvider =
			layoutDisplayPageProvider.getLayoutDisplayPageObjectProvider(
				new InfoItemReference(className, classPK));

		if (layoutDisplayPageObjectProvider == null) {
			return;
		}

		Map<Locale, String> paths = new HashMap<>();

		for (Locale locale :
				_language.getAvailableLocales(
					layoutDisplayPageObjectProvider.getGroupId())) {

			String urlTitle = layoutDisplayPageObjectProvider.getURLTitle(
				locale);

			if (Validator.isNull(urlTitle)) {
				continue;
			}

			paths.put(
				locale, layoutDisplayPageProvider.getURLSeparator() + urlTitle);
		}

		_addURLs(
			companyId, layoutDisplayPageObjectProvider.getGroupId(), paths,
			null, urls, virtualHostnamesMap);
	}

	private void _addURLs(
		String defaultPath, Set<Locale> locales, Map<Locale, String> paths,
		String portalURL, String sitePath, Set<String> urls,
		Locale virtualHostLocale) {

		Set<String> unprefixedPaths = new LinkedHashSet<>();

		if (virtualHostLocale != null) {
			unprefixedPaths.add(
				paths.getOrDefault(virtualHostLocale, defaultPath));
		}
		else {
			unprefixedPaths.addAll(paths.values());

			if (defaultPath != null) {
				unprefixedPaths.add(defaultPath);
			}
		}

		for (String path : unprefixedPaths) {
			_addURL(portalURL, sitePath + path, urls);
		}

		for (Locale locale : locales) {
			String path = paths.getOrDefault(locale, defaultPath);

			if (path == null) {
				continue;
			}

			_addURL(
				portalURL,
				StringBundler.concat(
					StringPool.SLASH,
					_portal.getI18nPathLanguageId(
						locale, LocaleUtil.toLanguageId(locale)),
					sitePath, path),
				urls);
		}
	}

	private void _flush(long companyId) throws PortalException {
		Map<Long, Set<String>> cacheTagsMap = null;
		Map<Long, Set<String>> friendlyURLsMap = null;
		boolean purgeAll = false;
		Map<Long, Set<String>> virtualHostnamesMap = null;

		synchronized (this) {
			cacheTagsMap = _cacheTagsMaps.remove(companyId);
			friendlyURLsMap = _friendlyURLsMaps.remove(companyId);
			purgeAll = _purgeAllCompanyIds.remove(companyId);
			virtualHostnamesMap = _virtualHostnamesMaps.remove(companyId);
		}

		CDNTemplate cdnTemplate = _cdnTemplateRegistry.fetchCDNTemplate(
			companyId);

		if (cdnTemplate == null) {
			return;
		}

		CDNConfiguration cdnConfiguration = _getCDNConfiguration(companyId);

		List<String> urls = null;

		if (!purgeAll && cdnConfiguration.purgeByURL()) {
			urls = _getURLs(
				cacheTagsMap, cdnConfiguration.cacheTagNamespace(), companyId,
				friendlyURLsMap,
				cdnTemplate.getMaxURLsPerRequest() * _MAX_URL_REQUESTS,
				virtualHostnamesMap);

			if (urls == null) {
				purgeAll = true;
			}
		}

		if (purgeAll) {
			_send(
				0, Collections.emptyList(), companyId, true,
				cdnTemplate.getKey(), Collections.emptyList());

			return;
		}

		if (urls != null) {
			int maxURLsPerRequest = cdnTemplate.getMaxURLsPerRequest();

			for (int i = 0; i < urls.size(); i += maxURLsPerRequest) {
				_send(
					0, Collections.emptyList(), companyId, false,
					cdnTemplate.getKey(),
					ListUtil.subList(urls, i, i + maxURLsPerRequest));
			}

			return;
		}

		int maxCacheTagsPerRequest = cdnTemplate.getMaxCacheTagsPerRequest();

		List<String> cacheTagsList = _getCacheTags(
			cacheTagsMap, companyId, maxCacheTagsPerRequest);

		for (int i = 0; i < cacheTagsList.size(); i += maxCacheTagsPerRequest) {
			_send(
				0,
				ListUtil.subList(cacheTagsList, i, i + maxCacheTagsPerRequest),
				companyId, false, cdnTemplate.getKey(),
				Collections.emptyList());
		}
	}

	private CDNConfiguration _getCDNConfiguration(long companyId)
		throws ConfigurationException {

		return _configurationProvider.getCompanyConfiguration(
			CDNConfiguration.class, companyId);
	}

	private List<String> _getCacheTags(
			Map<Long, Set<String>> cacheTagsMap, long companyId,
			int maxCacheTagsPerRequest)
		throws ConfigurationException {

		Set<String> cacheTags = new LinkedHashSet<>();

		CDNConfiguration cdnConfiguration = _getCDNConfiguration(companyId);

		CDNCacheTagBuilder cdnCacheTagBuilder = new CDNCacheTagBuilder(
			cdnConfiguration.cacheTagNamespace());

		for (Map.Entry<Long, Set<String>> entry : cacheTagsMap.entrySet()) {
			long groupId = entry.getKey();
			Set<String> groupCacheTags = entry.getValue();

			if ((groupId == 0) ||
				(groupCacheTags.size() <= maxCacheTagsPerRequest)) {

				cacheTags.addAll(groupCacheTags);

				continue;
			}

			if (_log.isDebugEnabled()) {
				_log.debug(
					StringBundler.concat(
						"Purging group ", groupId, " instead of ",
						groupCacheTags.size(), " cache tags"));
			}

			Group group = _groupLocalService.fetchGroup(groupId);

			if ((group != null) && (group.isCompany() || group.isDepot())) {
				cdnCacheTagBuilder.add(Company.class.getName(), companyId);
			}
			else {
				cdnCacheTagBuilder.add(Group.class.getName(), groupId);
			}
		}

		cacheTags.addAll(cdnCacheTagBuilder.build());

		return new ArrayList<>(cacheTags);
	}

	private String _getPortalURL(String hostname) {
		boolean secure = Http.HTTPS.equals(
			PropsUtil.get(PropsKeys.WEB_SERVER_PROTOCOL));

		return _portal.getPortalURL(
			hostname, _portal.getPortalServerPort(secure), secure);
	}

	private List<String> _getURLs(
			Map<Long, Set<String>> cacheTagsMap, String cacheTagNamespace,
			long companyId, Map<Long, Set<String>> friendlyURLsMap, int maxURLs,
			Map<Long, Set<String>> virtualHostnamesMap)
		throws PortalException {

		CDNCacheTagBuilder cdnCacheTagBuilder = new CDNCacheTagBuilder(
			cacheTagNamespace);
		Set<Long> groupIds = new LinkedHashSet<>();
		Set<String> urls = new LinkedHashSet<>();

		for (Map.Entry<Long, Set<String>> entry : cacheTagsMap.entrySet()) {
			for (String cacheTag : entry.getValue()) {
				long groupId = cdnCacheTagBuilder.getGroupId(cacheTag);

				if (groupId > 0) {
					groupIds.add(groupId);

					continue;
				}

				Map<String, Long> classPKs = cdnCacheTagBuilder.getClassPKs(
					cacheTag);

				if (classPKs.containsKey(Company.class.getName()) ||
					(classPKs.isEmpty() && (entry.getKey() == 0))) {

					return null;
				}

				if (classPKs.isEmpty()) {
					groupIds.add(entry.getKey());
				}

				for (Map.Entry<String, Long> classPKEntry :
						classPKs.entrySet()) {

					_addURLs(
						classPKEntry.getKey(), classPKEntry.getValue(),
						companyId, groupIds, urls, virtualHostnamesMap);
				}
			}
		}

		for (Map.Entry<Long, Set<String>> entry : friendlyURLsMap.entrySet()) {
			for (String friendlyURL : entry.getValue()) {
				_addURLs(
					companyId, entry.getKey(), Collections.emptyMap(),
					friendlyURL, urls, virtualHostnamesMap);
			}
		}

		for (long groupId : groupIds) {
			Group group = _groupLocalService.fetchGroup(groupId);

			if (group == null) {
				continue;
			}

			if (group.isCompany() || group.isDepot() ||
				(_layoutLocalService.getLayoutsCount(groupId, false) >
					maxURLs)) {

				return null;
			}

			for (Layout layout :
					_layoutLocalService.getLayouts(groupId, false)) {

				_addLayoutURLs(companyId, layout, urls, virtualHostnamesMap);
			}
		}

		if (urls.size() > maxURLs) {
			return null;
		}

		return new ArrayList<>(urls);
	}

	private Locale _getVirtualHostLocale(
		long companyId, long groupId, String languageId) {

		int localePrependFriendlyURLStyle = _prefsProps.getInteger(
			companyId, PropsKeys.LOCALE_PREPEND_FRIENDLY_URL_STYLE);

		if ((localePrependFriendlyURLStyle != 0) ||
			Validator.isNull(languageId) ||
			!_language.isAvailableLocale(groupId, languageId)) {

			return null;
		}

		return LocaleUtil.fromLanguageId(languageId, false);
	}

	private boolean _isStagingGroup(long groupId) {
		Group group = _groupLocalService.fetchGroup(groupId);

		if ((group != null) && group.isStagingGroup()) {
			return true;
		}

		return false;
	}

	private void _purge(
		Set<String> cacheTags, long companyId,
		Map<Long, Set<String>> friendlyURLsMap, long groupId, boolean purgeAll,
		Map<Long, Set<String>> virtualHostnamesMap) {

		if (_cdnTemplateRegistry.fetchCDNTemplate(companyId) == null) {
			return;
		}

		try {
			CDNConfiguration cdnConfiguration = _getCDNConfiguration(companyId);

			TransactionCallbackUtil.registerCommitCallback(
				() -> {
					_add(
						cacheTags, cdnConfiguration.coalesceWindowMs(),
						companyId, friendlyURLsMap, groupId, purgeAll,
						virtualHostnamesMap);

					return null;
				});
		}
		catch (ConfigurationException configurationException) {
			_log.error(configurationException);
		}
	}

	private void _schedule(
		long delay, UnsafeRunnable<Exception> unsafeRunnable) {

		_scheduledExecutorService.schedule(
			() -> {
				try {
					unsafeRunnable.run();
				}
				catch (Exception exception) {
					_log.error(exception);
				}
				finally {
					ThreadLocalCacheManager.clearAll(Lifecycle.REQUEST);

					CentralizedThreadLocal.
						clearShortLivedCentralizedThreadLocals();
				}
			},
			delay, TimeUnit.MILLISECONDS);
	}

	private void _send(
			int attempt, List<String> cacheTags, long companyId,
			boolean purgeAll, String templateKey, List<String> urls)
		throws ConfigurationException {

		CDNConfiguration cdnConfiguration = _getCDNConfiguration(companyId);

		CDNTemplate cdnTemplate = _cdnTemplateRegistry.fetchCDNTemplate(
			companyId);

		if ((cdnTemplate == null) ||
			!Objects.equals(cdnTemplate.getKey(), templateKey)) {

			if (_log.isDebugEnabled()) {
				_log.debug(
					"Skipping the CDN purge because the CDN configuration " +
						"changed for company " + companyId);
			}

			return;
		}

		String message = StringBundler.concat(
			"Unable to purge ",
			purgeAll ? "everything" : ListUtil.concat(cacheTags, urls),
			" from the CDN of company ", companyId);

		try {
			String credential = SecretResolverUtil.resolve(
				companyId, cdnConfiguration.credential());

			int status = 0;

			if (purgeAll) {
				status = cdnTemplate.purgeAll(
					cdnConfiguration, credential, cdnConfiguration.softPurge());
			}
			else if (urls.isEmpty()) {
				status = cdnTemplate.purgeCacheTags(
					cacheTags, cdnConfiguration, credential,
					cdnConfiguration.softPurge());
			}
			else {
				status = cdnTemplate.purgeURLs(
					cdnConfiguration, credential, cdnConfiguration.softPurge(),
					urls);
			}

			if ((status >= HttpServletResponse.SC_OK) &&
				(status < HttpServletResponse.SC_MULTIPLE_CHOICES)) {

				return;
			}

			message = StringBundler.concat(message, " with status ", status);

			if ((status != _STATUS_CODE_TOO_MANY_REQUESTS) &&
				(status < HttpServletResponse.SC_INTERNAL_SERVER_ERROR)) {

				_log.error(message);

				return;
			}
		}
		catch (Exception exception) {
			if (_log.isDebugEnabled()) {
				_log.debug(exception);
			}

			message = StringBundler.concat(message, ": ", exception);
		}

		if (attempt >= _RETRY_COUNT_MAX) {
			_log.error(message);

			return;
		}

		long delay = _RETRY_DELAY_MS << attempt;

		if (_log.isWarnEnabled()) {
			_log.warn(
				StringBundler.concat(message, ". Retrying in ", delay, " ms."));
		}

		_schedule(
			delay,
			() -> _send(
				attempt + 1, cacheTags, companyId, purgeAll, templateKey,
				urls));
	}

	private static final int _MAX_URL_REQUESTS = 100;

	private static final int _RETRY_COUNT_MAX = 3;

	private static final long _RETRY_DELAY_MS = 1000;

	private static final int _STATUS_CODE_TOO_MANY_REQUESTS = 429;

	private static final Log _log = LogFactoryUtil.getLog(
		CDNPurgeManagerImpl.class);

	private final Map<Long, Map<Long, Set<String>>> _cacheTagsMaps =
		new HashMap<>();

	@Reference
	private CDNTemplateRegistry _cdnTemplateRegistry;

	@Reference
	private CompanyLocalService _companyLocalService;

	@Reference
	private ConfigurationProvider _configurationProvider;

	private final Map<Long, Map<Long, Set<String>>> _friendlyURLsMaps =
		new HashMap<>();

	@Reference
	private GroupLocalService _groupLocalService;

	@Reference
	private Language _language;

	@Reference
	private LayoutDisplayPageProviderRegistry
		_layoutDisplayPageProviderRegistry;

	@Reference
	private LayoutLocalService _layoutLocalService;

	@Reference
	private Portal _portal;

	@Reference
	private PrefsProps _prefsProps;

	private final Set<Long> _purgeAllCompanyIds = new HashSet<>();
	private ScheduledExecutorService _scheduledExecutorService;
	private ServiceTrackerMap
		<String, CDNPurgeCacheTagsContributor<BaseModel<?>>> _serviceTrackerMap;
	private final Map<Long, Map<Long, Set<String>>> _virtualHostnamesMaps =
		new HashMap<>();

}