/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.purge;

import com.liferay.cdn.configuration.CDNConfiguration;
import com.liferay.cdn.internal.cache.tag.CDNCacheTagBuilder;
import com.liferay.cdn.internal.template.CDNTemplateRegistryImpl;
import com.liferay.cdn.template.CDNTemplate;
import com.liferay.info.item.InfoItemReference;
import com.liferay.layout.display.page.LayoutDisplayPageObjectProvider;
import com.liferay.layout.display.page.LayoutDisplayPageProvider;
import com.liferay.layout.display.page.LayoutDisplayPageProviderRegistry;
import com.liferay.osgi.service.tracker.collections.map.ServiceTrackerMap;
import com.liferay.petra.lang.SafeCloseable;
import com.liferay.petra.string.StringBundler;
import com.liferay.petra.string.StringPool;
import com.liferay.portal.configuration.module.configuration.ConfigurationProvider;
import com.liferay.portal.kernel.change.tracking.CTCollectionThreadLocal;
import com.liferay.portal.kernel.feature.flag.FeatureFlagManagerUtil;
import com.liferay.portal.kernel.language.Language;
import com.liferay.portal.kernel.model.BaseModel;
import com.liferay.portal.kernel.model.Company;
import com.liferay.portal.kernel.model.Group;
import com.liferay.portal.kernel.model.Layout;
import com.liferay.portal.kernel.model.LayoutSet;
import com.liferay.portal.kernel.model.User;
import com.liferay.portal.kernel.service.CompanyLocalService;
import com.liferay.portal.kernel.service.GroupLocalService;
import com.liferay.portal.kernel.service.LayoutLocalService;
import com.liferay.portal.kernel.test.ReflectionTestUtil;
import com.liferay.portal.kernel.test.util.RandomTestUtil;
import com.liferay.portal.kernel.util.HashMapBuilder;
import com.liferay.portal.kernel.util.LocaleUtil;
import com.liferay.portal.kernel.util.Portal;
import com.liferay.portal.kernel.util.PrefsProps;
import com.liferay.portal.kernel.util.PropsKeys;
import com.liferay.portal.kernel.util.SetUtil;
import com.liferay.portal.kernel.util.TreeMapBuilder;
import com.liferay.portal.test.rule.LiferayUnitTestRule;

import java.io.IOException;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * @author Gianmarco Brunialti Masera
 */
public class CDNPurgeManagerImplTest {

	@ClassRule
	@Rule
	public static final LiferayUnitTestRule liferayUnitTestRule =
		LiferayUnitTestRule.INSTANCE;

	@Before
	public void setUp() throws Exception {
		Mockito.when(
			_cdnConfiguration.cacheTagNamespace()
		).thenReturn(
			_CACHE_TAG_NAMESPACE
		);

		Mockito.when(
			_cdnConfiguration.coalesceWindowMs()
		).thenReturn(
			_COALESCE_WINDOW_MS
		);

		Mockito.when(
			_cdnConfiguration.credential()
		).thenReturn(
			_CREDENTIAL
		);

		Mockito.when(
			_cdnConfiguration.enabled()
		).thenReturn(
			true
		);

		Mockito.when(
			_cdnConfiguration.softPurge()
		).thenReturn(
			true
		);

		Mockito.when(
			_cdnConfiguration.templateKey()
		).thenReturn(
			_TEMPLATE_KEY
		);

		Mockito.when(
			_cdnTemplate.getKey()
		).thenReturn(
			_TEMPLATE_KEY
		);

		Mockito.when(
			_cdnTemplate.getMaxCacheTagsPerRequest()
		).thenReturn(
			2
		);

		Mockito.when(
			_configurationProvider.getCompanyConfiguration(
				CDNConfiguration.class, _COMPANY_ID)
		).thenReturn(
			_cdnConfiguration
		);

		Mockito.when(
			_cdnPurgeCacheTagsContributorServiceTrackerMap.getService(
				Layout.class.getName())
		).thenReturn(
			_cdnPurgeCacheTagsContributor
		);

		Mockito.when(
			_serviceTrackerMap.getService(_TEMPLATE_KEY)
		).thenReturn(
			_cdnTemplate
		);

		_featureFlagManagerUtilMockedStatic.when(
			() -> FeatureFlagManagerUtil.isEnabled(_COMPANY_ID, "LPD-107638")
		).thenReturn(
			true
		);

		CDNTemplateRegistryImpl cdnTemplateRegistryImpl =
			new CDNTemplateRegistryImpl();

		ReflectionTestUtil.setFieldValue(
			cdnTemplateRegistryImpl, "_configurationProvider",
			_configurationProvider);
		ReflectionTestUtil.setFieldValue(
			cdnTemplateRegistryImpl, "_serviceTrackerMap", _serviceTrackerMap);

		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_cdnTemplateRegistry",
			cdnTemplateRegistryImpl);

		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_companyLocalService", _companyLocalService);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_configurationProvider",
			_configurationProvider);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_groupLocalService", _groupLocalService);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_language", _language);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_layoutDisplayPageProviderRegistry",
			_layoutDisplayPageProviderRegistry);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_layoutLocalService", _layoutLocalService);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_portal", _portal);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_prefsProps", _prefsProps);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_scheduledExecutorService",
			_scheduledExecutorService);
		ReflectionTestUtil.setFieldValue(
			_cdnPurgeManagerImpl, "_serviceTrackerMap",
			_cdnPurgeCacheTagsContributorServiceTrackerMap);
	}

	@After
	public void tearDown() {
		_featureFlagManagerUtilMockedStatic.close();
	}

	@Test
	public void testIsEnabled() {
		Assert.assertTrue(_cdnPurgeManagerImpl.isEnabled(_COMPANY_ID));

		Mockito.when(
			_cdnConfiguration.templateKey()
		).thenReturn(
			RandomTestUtil.randomString()
		);

		Assert.assertFalse(_cdnPurgeManagerImpl.isEnabled(_COMPANY_ID));

		Mockito.when(
			_cdnConfiguration.templateKey()
		).thenReturn(
			_TEMPLATE_KEY
		);

		Mockito.when(
			_cdnConfiguration.enabled()
		).thenReturn(
			false
		);

		Assert.assertFalse(_cdnPurgeManagerImpl.isEnabled(_COMPANY_ID));

		Mockito.when(
			_cdnConfiguration.enabled()
		).thenReturn(
			true
		);

		_featureFlagManagerUtilMockedStatic.when(
			() -> FeatureFlagManagerUtil.isEnabled(_COMPANY_ID, "LPD-107638")
		).thenReturn(
			false
		);

		Assert.assertFalse(_cdnPurgeManagerImpl.isEnabled(_COMPANY_ID));
	}

	@Test
	public void testPurge() throws Exception {
		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.eq(_cdnConfiguration),
				Mockito.eq(_CREDENTIAL), Mockito.eq(true))
		).thenReturn(
			200
		);

		long groupId = RandomTestUtil.randomLong();
		long plid = RandomTestUtil.randomLong();

		BaseModel<?> baseModel = _mockBaseModel(groupId, plid);

		BaseModel<?> originalBaseModel = Mockito.mock(BaseModel.class);

		_cdnPurgeManagerImpl.purge(originalBaseModel, baseModel);

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.verify(
			_cdnPurgeCacheTagsContributor
		).contribute(
			Mockito.any(), Mockito.eq(originalBaseModel), Mockito.eq(baseModel)
		);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList(_CACHE_TAG_NAMESPACE + "p" + plid), _cdnConfiguration,
			_CREDENTIAL, true
		);

		_cdnPurgeManagerImpl.purge(null, null);

		BaseModel<?> userBaseModel = Mockito.mock(BaseModel.class);

		Mockito.doReturn(
			User.class
		).when(
			userBaseModel
		).getModelClass();

		_cdnPurgeManagerImpl.purge(userBaseModel, userBaseModel);

		_cdnPurgeManagerImpl.purge(null, _mockBaseModel(groupId));

		try (SafeCloseable safeCloseable =
				CTCollectionThreadLocal.setCTCollectionIdWithSafeCloseable(
					RandomTestUtil.randomLong())) {

			_cdnPurgeManagerImpl.purge(originalBaseModel, baseModel);
		}

		Group group = _groupLocalService.fetchGroup(groupId);

		Mockito.when(
			group.isStagingGroup()
		).thenReturn(
			true
		);

		_cdnPurgeManagerImpl.purge(baseModel, null);

		Mockito.verifyNoInteractions(_scheduledExecutorService);
	}

	@Test
	public void testPurgeAboveMaxCacheTagsPerRequest() throws Exception {
		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.eq(_cdnConfiguration),
				Mockito.eq(_CREDENTIAL), Mockito.eq(true))
		).thenReturn(
			200
		);

		long companyGroupId = RandomTestUtil.randomLong();

		BaseModel<?> companyGroupBaseModel = _mockBaseModel(
			companyGroupId, RandomTestUtil.randomLong(),
			RandomTestUtil.randomLong(), RandomTestUtil.randomLong());

		Group companyGroup = _groupLocalService.fetchGroup(companyGroupId);

		Mockito.when(
			companyGroup.isCompany()
		).thenReturn(
			true
		);

		long depotGroupId = RandomTestUtil.randomLong();

		BaseModel<?> depotGroupBaseModel = _mockBaseModel(
			depotGroupId, RandomTestUtil.randomLong(),
			RandomTestUtil.randomLong(), RandomTestUtil.randomLong());

		Group depotGroup = _groupLocalService.fetchGroup(depotGroupId);

		Mockito.when(
			depotGroup.isDepot()
		).thenReturn(
			true
		);

		long groupId = RandomTestUtil.randomLong();
		long plid = RandomTestUtil.randomLong();

		_cdnPurgeManagerImpl.purge(
			null,
			_mockBaseModel(
				groupId, RandomTestUtil.randomLong(),
				RandomTestUtil.randomLong(), RandomTestUtil.randomLong()));
		_cdnPurgeManagerImpl.purge(null, depotGroupBaseModel);
		_cdnPurgeManagerImpl.purge(null, companyGroupBaseModel);
		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList("a", "b", "c"));

		long otherGroupId = RandomTestUtil.randomLong();

		_cdnPurgeManagerImpl.purge(null, _mockBaseModel(otherGroupId, plid));

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("a", "b"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("c", _CACHE_TAG_NAMESPACE + "p" + plid),
			_cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList(
				_CACHE_TAG_NAMESPACE + "s" + groupId,
				_CACHE_TAG_NAMESPACE + "c" + _COMPANY_ID),
			_cdnConfiguration, _CREDENTIAL, true
		);
	}

	@Test
	public void testPurgeAll() throws Exception {
		Mockito.when(
			_cdnTemplate.purgeAll(_cdnConfiguration, _CREDENTIAL, true)
		).thenReturn(
			200
		);

		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList("a", "b"));
		_cdnPurgeManagerImpl.purgeAll(_COMPANY_ID);

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.verify(
			_cdnTemplate
		).purgeAll(
			_cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verify(
			_cdnTemplate, Mockito.never()
		).purgeCacheTags(
			Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyBoolean()
		);

		Mockito.verifyNoInteractions(_scheduledExecutorService);
	}

	@Test
	public void testPurgeByURL() throws Exception {
		_setUpPurgeByURL();

		long groupId = RandomTestUtil.randomLong();

		_mockGroup(groupId, "www.example.com");

		Layout homeLayout = _mockLayout(groupId, "/home", "/inicio");

		long homePlid = homeLayout.getPlid();

		Mockito.when(
			_layoutLocalService.getDefaultPlid(groupId, false)
		).thenReturn(
			homePlid
		);

		Layout layout = _mockLayout(groupId, "/page", "/pagina");

		Assert.assertEquals(
			SetUtil.fromArray(
				"https://www.example.com/en/page",
				"https://www.example.com/es/pagina",
				"https://www.example.com/page",
				"https://www.example.com/pagina"),
			_purgeByURL(_CACHE_TAG_NAMESPACE + "p" + layout.getPlid()));

		Mockito.when(
			_layoutLocalService.getLayouts(groupId, false)
		).thenReturn(
			Arrays.asList(homeLayout, layout)
		);

		Assert.assertEquals(
			SetUtil.fromArray(
				"https://www.example.com/", "https://www.example.com/en",
				"https://www.example.com/en/home",
				"https://www.example.com/en/page", "https://www.example.com/es",
				"https://www.example.com/es/inicio",
				"https://www.example.com/es/pagina",
				"https://www.example.com/home",
				"https://www.example.com/inicio",
				"https://www.example.com/page",
				"https://www.example.com/pagina"),
			_purgeByURL(_CACHE_TAG_NAMESPACE + "s" + groupId));

		Mockito.when(
			_layoutLocalService.getLayouts(groupId, false)
		).thenReturn(
			Arrays.asList(layout)
		);

		long otherGroupId = RandomTestUtil.randomLong();

		_mockGroup(otherGroupId);

		Layout otherLayout = _mockLayout(otherGroupId, "/a", "/b");

		Mockito.when(
			_layoutLocalService.getLayouts(otherGroupId, false)
		).thenReturn(
			Arrays.asList(otherLayout)
		);

		Assert.assertEquals(
			SetUtil.fromArray(
				"https://www.example.com/en/page",
				"https://www.example.com/es/pagina",
				"https://www.example.com/page",
				"https://www.example.com/pagina",
				"https://company.example.com/a",
				"https://company.example.com/b",
				"https://company.example.com/en/a",
				"https://company.example.com/en/web/" + otherGroupId + "/a",
				"https://company.example.com/es/b",
				"https://company.example.com/es/web/" + otherGroupId + "/b",
				"https://company.example.com/web/" + otherGroupId + "/a",
				"https://company.example.com/web/" + otherGroupId + "/b"),
			_purgeByURL(
				StringBundler.concat(
					_CACHE_TAG_NAMESPACE, "l", groupId, "-",
					RandomTestUtil.randomLong()),
				_CACHE_TAG_NAMESPACE + "x" + otherGroupId));
	}

	@Test
	public void testPurgeByURLWithDisplayPage() throws Exception {
		_setUpPurgeByURL();

		long groupId = RandomTestUtil.randomLong();

		_mockGroup(groupId, "www.example.com");

		String className = RandomTestUtil.randomString();
		long classPK = RandomTestUtil.randomLong();

		LayoutDisplayPageObjectProvider<?> layoutDisplayPageObjectProvider =
			Mockito.mock(LayoutDisplayPageObjectProvider.class);

		Mockito.when(
			layoutDisplayPageObjectProvider.getGroupId()
		).thenReturn(
			groupId
		);

		Mockito.when(
			layoutDisplayPageObjectProvider.getURLTitle(LocaleUtil.SPAIN)
		).thenReturn(
			"articulo"
		);

		Mockito.when(
			layoutDisplayPageObjectProvider.getURLTitle(LocaleUtil.US)
		).thenReturn(
			"article"
		);

		LayoutDisplayPageProvider<?> layoutDisplayPageProvider = Mockito.mock(
			LayoutDisplayPageProvider.class);

		Mockito.doReturn(
			layoutDisplayPageObjectProvider
		).when(
			layoutDisplayPageProvider
		).getLayoutDisplayPageObjectProvider(
			new InfoItemReference(className, classPK)
		);

		Mockito.when(
			layoutDisplayPageProvider.getURLSeparator()
		).thenReturn(
			"/w/"
		);

		Mockito.doReturn(
			layoutDisplayPageProvider
		).when(
			_layoutDisplayPageProviderRegistry
		).getLayoutDisplayPageProviderByClassName(
			_COMPANY_ID, className
		);

		Map<String, String> prefixes = ReflectionTestUtil.getFieldValue(
			CDNCacheTagBuilder.class, "_prefixes");

		prefixes.put(className, "t");

		try {
			Assert.assertEquals(
				SetUtil.fromArray(
					"https://www.example.com/en/w/article",
					"https://www.example.com/es/w/articulo",
					"https://www.example.com/w/article",
					"https://www.example.com/w/articulo"),
				_purgeByURL(_CACHE_TAG_NAMESPACE + "t" + classPK));
			Assert.assertEquals(
				Collections.emptySet(),
				_purgeByURL(
					_CACHE_TAG_NAMESPACE + "t" + RandomTestUtil.randomLong()));
		}
		finally {
			prefixes.remove(className);
		}
	}

	@Test
	public void testPurgeByURLWithFriendlyURL() throws Exception {
		_setUpPurgeByURL();

		long groupId = RandomTestUtil.randomLong();

		BaseModel<?> baseModel = _mockBaseModel(groupId);

		_mockGroup(groupId, "www.example.com");

		Mockito.doAnswer(
			invocation -> {
				CDNCacheTagBuilder cdnCacheTagBuilder = invocation.getArgument(
					0);

				cdnCacheTagBuilder.addFriendlyURL(groupId, "/old");

				return null;
			}
		).when(
			_cdnPurgeCacheTagsContributor
		).contribute(
			Mockito.any(), Mockito.any(), Mockito.any()
		);

		_cdnPurgeManagerImpl.purge(baseModel, null);

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		ArgumentCaptor<List<String>> argumentCaptor = ArgumentCaptor.forClass(
			List.class);

		Mockito.verify(
			_cdnTemplate
		).purgeURLs(
			Mockito.eq(_cdnConfiguration), Mockito.eq(_CREDENTIAL),
			Mockito.eq(true), argumentCaptor.capture()
		);

		Assert.assertEquals(
			Arrays.asList(
				"https://www.example.com/old", "https://www.example.com/en/old",
				"https://www.example.com/es/old"),
			argumentCaptor.getValue());

		Mockito.when(
			_cdnConfiguration.purgeByURL()
		).thenReturn(
			false
		);

		_cdnPurgeManagerImpl.purge(baseModel, null);

		Mockito.verifyNoInteractions(_scheduledExecutorService);
	}

	@Test
	public void testPurgeByURLWithLanguageVirtualHostname() throws Exception {
		_setUpPurgeByURL();

		long groupId = RandomTestUtil.randomLong();

		Group group = _mockGroup(groupId);

		LayoutSet layoutSet = group.getPublicLayoutSet();

		Mockito.when(
			layoutSet.getVirtualHostnames()
		).thenReturn(
			TreeMapBuilder.put(
				"es.example.com", "es_ES"
			).put(
				"www.example.com", StringPool.BLANK
			).build()
		);

		Mockito.when(
			_language.isAvailableLocale(groupId, "es_ES")
		).thenReturn(
			true
		);

		Layout layout = _mockLayout(groupId, "/page", "/pagina");

		Set<String> urls = SetUtil.fromArray(
			"https://es.example.com/en/page",
			"https://es.example.com/es/pagina", "https://es.example.com/pagina",
			"https://www.example.com/en/page",
			"https://www.example.com/es/pagina", "https://www.example.com/page",
			"https://www.example.com/pagina");

		Assert.assertEquals(
			urls, _purgeByURL(_CACHE_TAG_NAMESPACE + "p" + layout.getPlid()));

		Mockito.when(
			_prefsProps.getInteger(
				_COMPANY_ID, PropsKeys.LOCALE_PREPEND_FRIENDLY_URL_STYLE)
		).thenReturn(
			1
		);

		urls.add("https://es.example.com/page");

		Assert.assertEquals(
			urls, _purgeByURL(_CACHE_TAG_NAMESPACE + "p" + layout.getPlid()));
	}

	@Test
	public void testPurgeByURLWithPurgeAll() throws Exception {
		_setUpPurgeByURL();

		Mockito.when(
			_cdnTemplate.purgeAll(_cdnConfiguration, _CREDENTIAL, true)
		).thenReturn(
			200
		);

		long groupId = RandomTestUtil.randomLong();

		Group group = _mockGroup(groupId, "www.example.com");

		Mockito.when(
			_layoutLocalService.getLayoutsCount(groupId, false)
		).thenReturn(
			(_MAX_URLS_PER_REQUEST * 100) + 1
		);

		long companyGroupId = RandomTestUtil.randomLong();

		Group companyGroup = _mockGroup(companyGroupId);

		Mockito.when(
			companyGroup.isCompany()
		).thenReturn(
			true
		);

		for (String cacheTag :
				new String[] {
					_CACHE_TAG_NAMESPACE + "c" + _COMPANY_ID,
					_CACHE_TAG_NAMESPACE + "s" + groupId,
					_CACHE_TAG_NAMESPACE + "s" + companyGroupId,
					RandomTestUtil.randomString()
				}) {

			_cdnPurgeManagerImpl.purgeCacheTags(
				_COMPANY_ID, Arrays.asList(cacheTag));

			_runScheduledRunnable(_COALESCE_WINDOW_MS);
		}

		Mockito.verify(
			_cdnTemplate, Mockito.times(4)
		).purgeAll(
			_cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verify(
			_cdnTemplate, Mockito.never()
		).purgeURLs(
			Mockito.any(), Mockito.any(), Mockito.anyBoolean(), Mockito.any()
		);

		Mockito.verify(
			group, Mockito.never()
		).getPublicLayoutSet();
	}

	@Test
	public void testPurgeByURLWithVirtualHostname() throws Exception {
		_setUpPurgeByURL();

		long groupId = RandomTestUtil.randomLong();

		BaseModel<?> baseModel = _mockBaseModel(groupId);

		_mockGroup(groupId, "www.example.com");

		Layout layout = _mockLayout(groupId, "/page", "/pagina");

		Mockito.when(
			_layoutLocalService.getLayouts(groupId, false)
		).thenReturn(
			Arrays.asList(layout)
		);

		Mockito.doAnswer(
			invocation -> {
				CDNCacheTagBuilder cdnCacheTagBuilder = invocation.getArgument(
					0);

				cdnCacheTagBuilder.add(Group.class.getName(), groupId);
				cdnCacheTagBuilder.addVirtualHostname(
					groupId, "old.example.com");
				cdnCacheTagBuilder.addVirtualHostname(
					groupId, "www.example.com");

				return null;
			}
		).when(
			_cdnPurgeCacheTagsContributor
		).contribute(
			Mockito.any(), Mockito.any(), Mockito.any()
		);

		_cdnPurgeManagerImpl.purge(baseModel, null);

		Assert.assertEquals(
			SetUtil.fromArray(
				"https://old.example.com/en/page",
				"https://old.example.com/es/pagina",
				"https://old.example.com/page",
				"https://old.example.com/pagina",
				"https://www.example.com/en/page",
				"https://www.example.com/es/pagina",
				"https://www.example.com/page",
				"https://www.example.com/pagina"),
			_getPurgedURLs());
	}

	@Test
	public void testPurgeCacheTags() throws Exception {
		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.eq(_cdnConfiguration),
				Mockito.eq(_CREDENTIAL), Mockito.eq(true))
		).thenReturn(
			200
		);

		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList("a", "b"));
		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList("b", "c"));
		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Collections.emptyList());

		Mockito.verifyNoInteractions(_cdnTemplate);

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("a", "b"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("c"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verifyNoInteractions(_scheduledExecutorService);

		_cdnPurgeManagerImpl.purgeCacheTags(_COMPANY_ID, Arrays.asList("d"));

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("d"), _cdnConfiguration, _CREDENTIAL, true
		);
	}

	@Test
	public void testPurgeCacheTagsWithFailure() throws Exception {
		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.any(), Mockito.any(),
				Mockito.anyBoolean())
		).thenReturn(
			503
		);

		_cdnPurgeManagerImpl.purgeCacheTags(_COMPANY_ID, Arrays.asList("a"));

		_runScheduledRunnable(_COALESCE_WINDOW_MS);
		_runScheduledRunnable(1000);
		_runScheduledRunnable(2000);
		_runScheduledRunnable(4000);

		Mockito.verify(
			_cdnTemplate, Mockito.times(4)
		).purgeCacheTags(
			Arrays.asList("a"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verifyNoInteractions(_scheduledExecutorService);

		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.any(), Mockito.any(),
				Mockito.anyBoolean())
		).thenThrow(
			new IOException()
		).thenReturn(
			429
		).thenReturn(
			403
		);

		_cdnPurgeManagerImpl.purgeCacheTags(_COMPANY_ID, Arrays.asList("b"));

		_runScheduledRunnable(_COALESCE_WINDOW_MS);
		_runScheduledRunnable(1000);
		_runScheduledRunnable(2000);

		Mockito.verify(
			_cdnTemplate, Mockito.times(3)
		).purgeCacheTags(
			Arrays.asList("b"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verifyNoInteractions(_scheduledExecutorService);

		Mockito.when(
			_cdnTemplate.purgeCacheTags(
				Mockito.any(), Mockito.any(), Mockito.any(),
				Mockito.anyBoolean())
		).thenReturn(
			503
		);

		_cdnPurgeManagerImpl.purgeCacheTags(_COMPANY_ID, Arrays.asList("c"));

		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		Mockito.when(
			_cdnTemplate.getKey()
		).thenReturn(
			RandomTestUtil.randomString()
		);

		_runScheduledRunnable(1000);

		Mockito.verify(
			_cdnTemplate
		).purgeCacheTags(
			Arrays.asList("c"), _cdnConfiguration, _CREDENTIAL, true
		);

		Mockito.verifyNoInteractions(_scheduledExecutorService);
	}

	@Test
	public void testPurgeCacheTagsWithFeatureFlagDisabled() {
		_featureFlagManagerUtilMockedStatic.when(
			() -> FeatureFlagManagerUtil.isEnabled(_COMPANY_ID, "LPD-107638")
		).thenReturn(
			false
		);

		_cdnPurgeManagerImpl.purgeAll(_COMPANY_ID);
		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList("a", "b"));

		Mockito.verifyNoInteractions(_scheduledExecutorService);
	}

	private Set<String> _getPurgedURLs() throws Exception {
		_runScheduledRunnable(_COALESCE_WINDOW_MS);

		ArgumentCaptor<List<String>> argumentCaptor = ArgumentCaptor.forClass(
			List.class);

		Mockito.verify(
			_cdnTemplate, Mockito.atLeast(0)
		).purgeURLs(
			Mockito.eq(_cdnConfiguration), Mockito.eq(_CREDENTIAL),
			Mockito.eq(true), argumentCaptor.capture()
		);

		Set<String> urls = new HashSet<>();

		for (List<String> batchURLs : argumentCaptor.getAllValues()) {
			Assert.assertTrue(batchURLs.size() <= _MAX_URLS_PER_REQUEST);

			urls.addAll(batchURLs);
		}

		Mockito.clearInvocations(_cdnTemplate);

		return urls;
	}

	private BaseModel<?> _mockBaseModel(long groupId, long... plids)
		throws Exception {

		BaseModel<?> baseModel = Mockito.mock(BaseModel.class);

		Mockito.doReturn(
			Layout.class
		).when(
			baseModel
		).getModelClass();

		Mockito.doAnswer(
			invocation -> {
				CDNCacheTagBuilder cdnCacheTagBuilder = invocation.getArgument(
					0);

				for (long plid : plids) {
					cdnCacheTagBuilder.add(Layout.class.getName(), plid);
				}

				return null;
			}
		).when(
			_cdnPurgeCacheTagsContributor
		).contribute(
			Mockito.any(), Mockito.any(), Mockito.eq(baseModel)
		);

		Mockito.when(
			_cdnPurgeCacheTagsContributor.getCompanyId(baseModel)
		).thenReturn(
			_COMPANY_ID
		);

		Mockito.when(
			_cdnPurgeCacheTagsContributor.getGroupId(baseModel)
		).thenReturn(
			groupId
		);

		Mockito.when(
			_groupLocalService.fetchGroup(groupId)
		).thenReturn(
			Mockito.mock(Group.class)
		);

		return baseModel;
	}

	private Group _mockGroup(long groupId, String... virtualHostnames) {
		Group group = Mockito.mock(Group.class);

		Mockito.when(
			group.getFriendlyURL()
		).thenReturn(
			"/" + groupId
		);

		LayoutSet layoutSet = Mockito.mock(LayoutSet.class);

		Mockito.when(
			layoutSet.getCompanyFallbackVirtualHostname()
		).thenReturn(
			"company.example.com"
		);

		TreeMap<String, String> virtualHostnamesMap = new TreeMap<>();

		for (String virtualHostname : virtualHostnames) {
			virtualHostnamesMap.put(virtualHostname, StringPool.BLANK);
		}

		Mockito.when(
			layoutSet.getVirtualHostnames()
		).thenReturn(
			virtualHostnamesMap
		);

		Mockito.when(
			group.getPublicLayoutSet()
		).thenReturn(
			layoutSet
		);

		Mockito.when(
			_groupLocalService.fetchGroup(groupId)
		).thenReturn(
			group
		);

		Mockito.when(
			_language.getAvailableLocales(groupId)
		).thenReturn(
			new LinkedHashSet<>(Arrays.asList(LocaleUtil.US, LocaleUtil.SPAIN))
		);

		return group;
	}

	private Layout _mockLayout(
		long groupId, String friendlyURL, String spanishFriendlyURL) {

		Layout layout = Mockito.mock(Layout.class);

		Mockito.when(
			layout.getFriendlyURL()
		).thenReturn(
			friendlyURL
		);

		Mockito.when(
			layout.getFriendlyURLMap()
		).thenReturn(
			HashMapBuilder.put(
				LocaleUtil.SPAIN, spanishFriendlyURL
			).put(
				LocaleUtil.US, friendlyURL
			).build()
		);

		Mockito.when(
			layout.getGroupId()
		).thenReturn(
			groupId
		);

		long plid = RandomTestUtil.randomLong();

		Mockito.when(
			layout.getPlid()
		).thenReturn(
			plid
		);

		Mockito.when(
			_layoutLocalService.fetchLayout(plid)
		).thenReturn(
			layout
		);

		return layout;
	}

	private Set<String> _purgeByURL(String... cacheTags) throws Exception {
		_cdnPurgeManagerImpl.purgeCacheTags(
			_COMPANY_ID, Arrays.asList(cacheTags));

		return _getPurgedURLs();
	}

	private void _runScheduledRunnable(long delay) {
		ArgumentCaptor<Runnable> argumentCaptor = ArgumentCaptor.forClass(
			Runnable.class);

		Mockito.verify(
			_scheduledExecutorService
		).schedule(
			argumentCaptor.capture(), Mockito.eq(delay),
			Mockito.eq(TimeUnit.MILLISECONDS)
		);

		Mockito.clearInvocations(_scheduledExecutorService);

		Runnable runnable = argumentCaptor.getValue();

		runnable.run();
	}

	private void _setUpPurgeByURL() throws Exception {
		Mockito.when(
			_cdnConfiguration.purgeByURL()
		).thenReturn(
			true
		);

		Mockito.when(
			_cdnTemplate.getMaxURLsPerRequest()
		).thenReturn(
			_MAX_URLS_PER_REQUEST
		);

		Mockito.when(
			_cdnTemplate.purgeURLs(
				Mockito.eq(_cdnConfiguration), Mockito.eq(_CREDENTIAL),
				Mockito.eq(true), Mockito.any())
		).thenReturn(
			200
		);

		Company company = Mockito.mock(Company.class);

		Mockito.when(
			company.getVirtualHostname()
		).thenReturn(
			"company.example.com"
		);

		Mockito.when(
			_companyLocalService.getCompany(_COMPANY_ID)
		).thenReturn(
			company
		);

		Mockito.when(
			_portal.getI18nPathLanguageId(LocaleUtil.SPAIN, "es_ES")
		).thenReturn(
			"es"
		);

		Mockito.when(
			_portal.getI18nPathLanguageId(LocaleUtil.US, "en_US")
		).thenReturn(
			"en"
		);

		Mockito.when(
			_portal.getPathFriendlyURLPublic()
		).thenReturn(
			"/web"
		);

		Mockito.when(
			_portal.getPortalURL(
				Mockito.anyString(), Mockito.anyInt(), Mockito.anyBoolean())
		).thenAnswer(
			invocation -> "https://" + invocation.getArgument(0)
		);
	}

	private static final String _CACHE_TAG_NAMESPACE =
		RandomTestUtil.randomString();

	private static final long _COALESCE_WINDOW_MS = RandomTestUtil.randomLong();

	private static final long _COMPANY_ID = RandomTestUtil.randomLong();

	private static final String _CREDENTIAL = RandomTestUtil.randomString();

	private static final int _MAX_URLS_PER_REQUEST = 3;

	private static final String _TEMPLATE_KEY = RandomTestUtil.randomString();

	private final CDNConfiguration _cdnConfiguration = Mockito.mock(
		CDNConfiguration.class);
	private final CDNPurgeCacheTagsContributor<BaseModel<?>>
		_cdnPurgeCacheTagsContributor = Mockito.mock(
			CDNPurgeCacheTagsContributor.class);
	private final ServiceTrackerMap
		<String, CDNPurgeCacheTagsContributor<BaseModel<?>>>
			_cdnPurgeCacheTagsContributorServiceTrackerMap = Mockito.mock(
				ServiceTrackerMap.class);
	private final CDNPurgeManagerImpl _cdnPurgeManagerImpl =
		new CDNPurgeManagerImpl();
	private final CDNTemplate _cdnTemplate = Mockito.mock(CDNTemplate.class);
	private final CompanyLocalService _companyLocalService = Mockito.mock(
		CompanyLocalService.class);
	private final ConfigurationProvider _configurationProvider = Mockito.mock(
		ConfigurationProvider.class);
	private final MockedStatic<FeatureFlagManagerUtil>
		_featureFlagManagerUtilMockedStatic = Mockito.mockStatic(
			FeatureFlagManagerUtil.class);
	private final GroupLocalService _groupLocalService = Mockito.mock(
		GroupLocalService.class);
	private final Language _language = Mockito.mock(Language.class);
	private final LayoutDisplayPageProviderRegistry
		_layoutDisplayPageProviderRegistry = Mockito.mock(
			LayoutDisplayPageProviderRegistry.class);
	private final LayoutLocalService _layoutLocalService = Mockito.mock(
		LayoutLocalService.class);
	private final Portal _portal = Mockito.mock(Portal.class);
	private final PrefsProps _prefsProps = Mockito.mock(PrefsProps.class);
	private final ScheduledExecutorService _scheduledExecutorService =
		Mockito.mock(ScheduledExecutorService.class);
	private final ServiceTrackerMap<String, CDNTemplate> _serviceTrackerMap =
		Mockito.mock(ServiceTrackerMap.class);

}