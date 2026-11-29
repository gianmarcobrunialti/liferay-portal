/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.model.listener;

import com.liferay.cdn.internal.cache.tag.CDNCacheTagBuilder;
import com.liferay.portal.kernel.model.LayoutFriendlyURL;
import com.liferay.portal.kernel.test.util.RandomTestUtil;
import com.liferay.portal.test.rule.LiferayUnitTestRule;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

import org.junit.Assert;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import org.mockito.Mockito;

/**
 * @author Gianmarco Brunialti Masera
 */
public class LayoutFriendlyURLModelListenerTest {

	@ClassRule
	@Rule
	public static final LiferayUnitTestRule liferayUnitTestRule =
		LiferayUnitTestRule.INSTANCE;

	@Test
	public void testContribute() {
		long groupId = RandomTestUtil.randomLong();
		String friendlyURL = RandomTestUtil.randomString();

		LayoutFriendlyURL layoutFriendlyURL = _mockLayoutFriendlyURL(
			friendlyURL, groupId, false);

		Map<Long, Set<String>> friendlyURLsMap = Collections.singletonMap(
			groupId, Collections.singleton(friendlyURL));

		Assert.assertEquals(
			friendlyURLsMap, _contribute(layoutFriendlyURL, null));
		Assert.assertEquals(
			friendlyURLsMap,
			_contribute(
				layoutFriendlyURL,
				_mockLayoutFriendlyURL(
					RandomTestUtil.randomString(), groupId, false)));

		Assert.assertEquals(
			Collections.emptyMap(), _contribute(null, layoutFriendlyURL));
		Assert.assertEquals(
			Collections.emptyMap(),
			_contribute(
				layoutFriendlyURL,
				_mockLayoutFriendlyURL(friendlyURL, groupId, false)));
		Assert.assertEquals(
			Collections.emptyMap(),
			_contribute(
				_mockLayoutFriendlyURL(friendlyURL, groupId, true), null));
	}

	private Map<Long, Set<String>> _contribute(
		LayoutFriendlyURL originalLayoutFriendlyURL,
		LayoutFriendlyURL layoutFriendlyURL) {

		CDNCacheTagBuilder cdnCacheTagBuilder = new CDNCacheTagBuilder(
			RandomTestUtil.randomString());

		_layoutFriendlyURLModelListener.contribute(
			cdnCacheTagBuilder, originalLayoutFriendlyURL, layoutFriendlyURL);

		Assert.assertEquals(Collections.emptySet(), cdnCacheTagBuilder.build());

		return cdnCacheTagBuilder.getFriendlyURLsMap();
	}

	private LayoutFriendlyURL _mockLayoutFriendlyURL(
		String friendlyURL, long groupId, boolean privateLayout) {

		LayoutFriendlyURL layoutFriendlyURL = Mockito.mock(
			LayoutFriendlyURL.class);

		Mockito.when(
			layoutFriendlyURL.getFriendlyURL()
		).thenReturn(
			friendlyURL
		);

		Mockito.when(
			layoutFriendlyURL.getGroupId()
		).thenReturn(
			groupId
		);

		Mockito.when(
			layoutFriendlyURL.isPrivateLayout()
		).thenReturn(
			privateLayout
		);

		return layoutFriendlyURL;
	}

	private final LayoutFriendlyURLModelListener
		_layoutFriendlyURLModelListener = new LayoutFriendlyURLModelListener();

}