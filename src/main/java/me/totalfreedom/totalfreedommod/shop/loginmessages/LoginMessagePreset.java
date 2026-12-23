package me.totalfreedom.totalfreedommod.shop.loginmessages;

public record LoginMessagePreset(String id, String message, int price)
{
    public String purchaseId()
    {
        return "loginmessage:" + id;
    }
}
