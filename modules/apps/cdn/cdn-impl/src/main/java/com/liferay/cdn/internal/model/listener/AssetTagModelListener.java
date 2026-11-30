/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.model.listener;

import com.liferay.asset.kernel.model.AssetTag;
import com.liferay.asset.kernel.service.AssetEntryLocalService;
import com.liferay.cdn.internal.cache.tag.CDNAssetEntryCacheTagsUtil;
import com.liferay.cdn.internal.cache.tag.CDNCacheTagBuilder;
import com.liferay.cdn.internal.purge.CDNPurgeCacheTagsContributor;
import com.liferay.cdn.template.CDNTemplate;
import com.liferay.cdn.template.CDNTemplateRegistry;
import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.model.ModelListener;
import com.liferay.portal.kernel.service.GroupLocalService;

import java.util.Objects;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * @author Gianmarco Brunialti Masera
 */
@Component(
	property = "model.class.name=com.liferay.asset.kernel.model.AssetTag",
	service = {CDNPurgeCacheTagsContributor.class, ModelListener.class}
)
public class AssetTagModelListener extends BaseCDNModelListener<AssetTag> {

	@Override
	public void contribute(
			CDNCacheTagBuilder cdnCacheTagBuilder, AssetTag originalAssetTag,
			AssetTag assetTag)
		throws PortalException {

		AssetTag currentAssetTag = assetTag;

		if (currentAssetTag == null) {
			currentAssetTag = originalAssetTag;
		}

		CDNTemplate cdnTemplate = _cdnTemplateRegistry.fetchCDNTemplate(
			currentAssetTag.getCompanyId());

		if (cdnTemplate == null) {
			return;
		}

		long tagId = currentAssetTag.getTagId();

		CDNAssetEntryCacheTagsUtil.addCacheTags(
			_assetEntryLocalService.getAssetTagAssetEntriesCount(tagId),
			() -> _assetEntryLocalService.getAssetTagAssetEntries(tagId),
			cdnCacheTagBuilder, assetTag == null,
			_groupLocalService.getGroup(currentAssetTag.getGroupId()),
			cdnTemplate.getMaxCacheTagsPerRequest());
	}

	@Override
	public void onAfterCreate(AssetTag assetTag) {
	}

	@Override
	public void onAfterRemove(AssetTag assetTag) {
	}

	@Override
	public void onAfterUpdate(AssetTag originalAssetTag, AssetTag assetTag) {
		if (!Objects.equals(originalAssetTag.getName(), assetTag.getName())) {
			super.onAfterUpdate(originalAssetTag, assetTag);
		}
	}

	@Override
	public void onBeforeRemove(AssetTag assetTag) {
		cdnPurgeManager.purge(assetTag, null);
	}

	@Reference
	private AssetEntryLocalService _assetEntryLocalService;

	@Reference
	private CDNTemplateRegistry _cdnTemplateRegistry;

	@Reference
	private GroupLocalService _groupLocalService;

}