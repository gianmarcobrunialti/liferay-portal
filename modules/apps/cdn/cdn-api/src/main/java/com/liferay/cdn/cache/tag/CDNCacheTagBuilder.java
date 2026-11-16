/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.cache.tag;

import com.liferay.portal.kernel.model.BaseModel;
import com.liferay.portal.kernel.model.Layout;

import java.util.Set;

import org.osgi.annotation.versioning.ProviderType;

/**
 * @author Gianmarco Brunialti Masera
 */
@ProviderType
public interface CDNCacheTagBuilder {

	public String getCollectionCacheTag(
		long companyId, long groupId, long classNameId);

	public String getCompanyCacheTag(long companyId);

	public String getGroupCacheTag(long companyId, long groupId);

	public Set<String> getLayoutCacheTags(Layout layout);

	public String getModelCacheTag(
		long companyId, String className, long classPK);

	public String getOverflowCacheTag(long companyId, long groupId);

	public Set<String> getPurgeCacheTags(BaseModel<?> baseModel);

	public Set<String> getPurgeCacheTags(
		BaseModel<?> originalBaseModel, BaseModel<?> baseModel);

}