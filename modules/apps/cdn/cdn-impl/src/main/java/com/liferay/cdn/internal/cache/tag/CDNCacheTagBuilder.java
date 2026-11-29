/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.cache.tag;

import com.liferay.blogs.model.BlogsEntry;
import com.liferay.document.library.kernel.model.DLFileEntry;
import com.liferay.journal.model.JournalArticle;
import com.liferay.object.constants.ObjectDefinitionConstants;
import com.liferay.petra.string.CharPool;
import com.liferay.petra.string.StringBundler;
import com.liferay.portal.kernel.model.Company;
import com.liferay.portal.kernel.model.Group;
import com.liferay.portal.kernel.model.Layout;
import com.liferay.portal.kernel.repository.model.FileEntry;
import com.liferay.portal.kernel.util.GetterUtil;
import com.liferay.portal.kernel.util.HashMapBuilder;
import com.liferay.portal.kernel.util.StringUtil;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * @author Gianmarco Brunialti Masera
 */
public class CDNCacheTagBuilder {

	public CDNCacheTagBuilder(String cacheTagNamespace) {
		_cacheTagNamespace = cacheTagNamespace;
	}

	public void add(String className, long classPK) {
		String prefix = _getPrefix(className);

		if (prefix == null) {
			return;
		}

		_cacheTags.add(
			StringBundler.concat(_cacheTagNamespace, prefix, classPK));
	}

	public void addCollection(long classNameId, long groupId) {
		_cacheTags.add(
			StringBundler.concat(
				_cacheTagNamespace, "l", groupId, "-", classNameId));
	}

	public void addFriendlyURL(long groupId, String friendlyURL) {
		Set<String> friendlyURLs = _friendlyURLsMap.computeIfAbsent(
			groupId, key -> new LinkedHashSet<>());

		friendlyURLs.add(friendlyURL);
	}

	public void addOverflow(long groupId) {
		_cacheTags.add(StringBundler.concat(_cacheTagNamespace, "x", groupId));
	}

	public void addVirtualHostname(long groupId, String virtualHostname) {
		Set<String> virtualHostnames = _virtualHostnamesMap.computeIfAbsent(
			groupId, key -> new LinkedHashSet<>());

		virtualHostnames.add(virtualHostname);
	}

	public Set<String> build() {
		return _cacheTags;
	}

	public Map<String, Long> getClassPKs(String cacheTag) {
		Map<String, Long> classPKs = new HashMap<>();

		for (Map.Entry<String, String> entry : _prefixes.entrySet()) {
			String prefix = _cacheTagNamespace + entry.getValue();

			if (!cacheTag.startsWith(prefix)) {
				continue;
			}

			long classPK = GetterUtil.getLong(
				cacheTag.substring(prefix.length()));

			if (classPK <= 0) {
				continue;
			}

			classPKs.put(entry.getKey(), classPK);
		}

		return classPKs;
	}

	public Map<Long, Set<String>> getFriendlyURLsMap() {
		return _friendlyURLsMap;
	}

	public long getGroupId(String cacheTag) {
		for (String prefix :
				new String[] {"l", _prefixes.get(Group.class.getName()), "x"}) {

			prefix = _cacheTagNamespace + prefix;

			if (cacheTag.startsWith(prefix)) {
				String[] parts = StringUtil.split(
					cacheTag.substring(prefix.length()), CharPool.DASH);

				return GetterUtil.getLong(parts[0]);
			}
		}

		return 0;
	}

	public Map<Long, Set<String>> getVirtualHostnamesMap() {
		return _virtualHostnamesMap;
	}

	public boolean hasPrefix(String className) {
		if (_getPrefix(className) != null) {
			return true;
		}

		return false;
	}

	private String _getPrefix(String className) {
		if (StringUtil.startsWith(
				className,
				ObjectDefinitionConstants.
					CLASS_NAME_PREFIX_CUSTOM_OBJECT_DEFINITION)) {

			return "o";
		}

		return _prefixes.get(className);
	}

	private static final Map<String, String> _prefixes = HashMapBuilder.put(
		BlogsEntry.class.getName(), "b"
	).put(
		Company.class.getName(), "c"
	).put(
		DLFileEntry.class.getName(), "d"
	).put(
		FileEntry.class.getName(), "d"
	).put(
		Group.class.getName(), "s"
	).put(
		JournalArticle.class.getName(), "wc"
	).put(
		Layout.class.getName(), "p"
	).build();

	private final String _cacheTagNamespace;
	private final Set<String> _cacheTags = new LinkedHashSet<>();
	private final Map<Long, Set<String>> _friendlyURLsMap = new HashMap<>();
	private final Map<Long, Set<String>> _virtualHostnamesMap = new HashMap<>();

}