# -*- coding: utf-8 -*-
"""Demu 刷步 - Zepp Life 账号绑定路由"""
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from demu_auth.deps import get_current_user, get_db
from demu_auth.models import User
from demu_auth.security import mask_account

from app.database import ZeppBinding
from app.security import decrypt_zepp_secret, encrypt_zepp_secret

router = APIRouter(prefix="/api/zepp", tags=["zepp"])


class ZeppIn(BaseModel):
    zepp_user: str = Field(min_length=3, max_length=128)
    zepp_password: str = Field(min_length=1, max_length=128)


@router.put("")
def upsert_binding(data: ZeppIn, user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    """绑定 / 更新 Zepp Life 账号。凭据 AES 加密后入库，不落明文。"""
    binding = db.query(ZeppBinding).filter(ZeppBinding.user_id == user.id).first()
    enc_user = encrypt_zepp_secret(data.zepp_user.strip())
    enc_pwd = encrypt_zepp_secret(data.zepp_password)
    if binding is None:
        binding = ZeppBinding(user_id=user.id, zepp_user=enc_user, zepp_password=enc_pwd)
        db.add(binding)
    else:
        binding.zepp_user = enc_user
        binding.zepp_password = enc_pwd
    db.commit()
    return {"ok": True, "zepp_account": mask_account(data.zepp_user.strip())}


@router.get("")
def get_binding(user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    binding = db.query(ZeppBinding).filter(ZeppBinding.user_id == user.id).first()
    if binding is None:
        return {"bound": False, "zepp_account": None}
    return {
        "bound": True,
        "zepp_account": mask_account(decrypt_zepp_secret(binding.zepp_user)),
        "updated_at": binding.updated_at.isoformat() if binding.updated_at else None,
    }
