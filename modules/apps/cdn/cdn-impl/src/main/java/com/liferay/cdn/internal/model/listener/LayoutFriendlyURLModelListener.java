/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.model.listener;

import com.liferay.cdn.internal.cache.tag.CDNCacheTagBuilder;
import com.liferay.cdn.internal.purge.CDNPurgeCacheTagsContributor;
import com.liferay.portal.kernel.model.LayoutFriendlyURL;
import com.liferay.portal.kernel.model.ModelListener;

import java.util.Objects;

import org.osgi.service.component.annotations.Component;

/**
 * @author Gianmarco Brunialti Masera
 */
@Component(
	property = "model.class.name=com.liferay.portal.kernel.model.LayoutFriendlyURL",
	service = {CDNPurgeCacheTagsContributor.class, ModelListener.class}
)
public class LayoutFriendlyURLModelListener
	extends BaseCDNModelListener<LayoutFriendlyURL> {

	@Override
	public void contribute(
		CDNCacheTagBuilder cdnCacheTagBuilder,
		LayoutFriendlyURL originalLayoutFriendlyURL,
		LayoutFriendlyURL layoutFriendlyURL) {

		if ((originalLayoutFriendlyURL == null) ||
			originalLayoutFriendlyURL.isPrivateLayout() ||
			((layoutFriendlyURL != null) &&
			 Objects.equals(
				 originalLayoutFriendlyURL.getFriendlyURL(),
				 layoutFriendlyURL.getFriendlyURL()))) {

			return;
		}

		cdnCacheTagBuilder.addFriendlyURL(
			originalLayoutFriendlyURL.getGroupId(),
			originalLayoutFriendlyURL.getFriendlyURL());
	}

}